package io.legado.app.data.repository.ai

import io.legado.app.domain.model.AiHttpException
import kotlinx.coroutines.delay
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.random.Random

/**
 * Round-robin key rotator for providers with multiple API keys.
 * Keys can be comma-separated or newline-separated in the provider's apiKey field.
 * Tracks per-key cooldowns across requests so exhausted/rate-limited keys are skipped automatically.
 */
internal class KeyRotator(rawKey: String) {

    private val keys: List<String> = rawKey
        .split(KEY_SPLIT_REGEX)
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()

    private var index: Int = pickInitialIndex()

    val keyCount: Int
        get() = keys.size

    val currentKey: String
        get() = if (keys.isEmpty()) "" else keys[index % keys.size]

    val hasMultipleKeys: Boolean
        get() = keys.size > 1

    /** Advance to the next key. Returns the new current key. */
    fun rotate(): String {
        if (keys.size > 1) {
            index = (index + 1) % keys.size
        }
        return currentKey
    }

    /**
     * Marks the current key as cooling down based on [error] and rotates to the next healthy key.
     * Returns true if a non-cooling-down backup key was found, false if all keys are now in cooldown.
     */
    fun rotateOnError(error: Exception): Boolean {
        if (keys.isEmpty()) return false
        val now = System.currentTimeMillis()
        val failedKey = currentKey
        if (failedKey.isNotEmpty()) {
            val cooldownMs = if (isQuotaOrAuthError(error)) QUOTA_COOLDOWN_MS else RATE_LIMIT_COOLDOWN_MS
            keyCooldownUntil[failedKey] = now + cooldownMs
        }
        if (keys.size <= 1) return false

        for (offset in 1 until keys.size) {
            val candidateIdx = (index + offset) % keys.size
            if (!isInCooldown(keys[candidateIdx], now)) {
                index = candidateIdx
                return true
            }
        }
        // All keys are in cooldown; advance to the one expiring soonest.
        index = (index + 1) % keys.size
        return false
    }

    private fun pickInitialIndex(): Int {
        if (keys.size <= 1) return 0
        val now = System.currentTimeMillis()
        val healthyIdx = keys.indexOfFirst { !isInCooldown(it, now) }
        if (healthyIdx >= 0) return healthyIdx
        return keys.indices.minByOrNull { keyCooldownUntil[keys[it]] ?: 0L } ?: 0
    }

    private fun isInCooldown(key: String, now: Long): Boolean {
        val until = keyCooldownUntil[key] ?: return false
        if (now >= until) {
            keyCooldownUntil.remove(key, until)
            return false
        }
        return true
    }

    companion object {
        private val KEY_SPLIT_REGEX = Regex("[,\r\n]+")
        private const val RATE_LIMIT_COOLDOWN_MS = 60_000L
        private const val QUOTA_COOLDOWN_MS = 15 * 60_000L
        private val keyCooldownUntil = ConcurrentHashMap<String, Long>()
    }
}

/**
 * Retry a block with exponential backoff + jitter.
 * Retries on [retryableStatusCodes] (default: 429, 502, 503), and rotates immediately without
 * backoff delay when [keyRotator] has a healthy backup key for quota/rate-limit/auth errors.
 */
internal suspend fun <T> retryWithBackoff(
    maxAttempts: Int = 3,
    baseDelayMs: Long = 1_000,
    maxDelayMs: Long = 30_000,
    retryableStatusCodes: Set<Int> = setOf(429, 502, 503),
    keyRotator: KeyRotator? = null,
    onRetry: (suspend (attempt: Int, delayMs: Long, error: Exception) -> Unit)? = null,
    block: suspend () -> T
): T {
    val effectiveMaxAttempts = if (keyRotator != null && keyRotator.hasMultipleKeys) {
        maxOf(maxAttempts, keyRotator.keyCount)
    } else {
        maxAttempts
    }
    var lastException: Exception? = null
    for (attempt in 1..effectiveMaxAttempts) {
        try {
            return block()
        } catch (e: Exception) {
            lastException = e
            if (attempt >= effectiveMaxAttempts) break

            if (keyRotator != null && keyRotator.hasMultipleKeys && isKeyRotationError(e)) {
                val switchedToHealthy = keyRotator.rotateOnError(e)
                if (switchedToHealthy) {
                    onRetry?.invoke(attempt, 0L, e)
                    continue
                }
                // All backup keys are exhausted/cooling down; fail fast on hard quota/auth errors.
                if (isQuotaOrAuthError(e)) break
            } else if (keyRotator != null && isKeyRotationError(e)) {
                keyRotator.rotateOnError(e)
            }

            if (!isRetryable(e, retryableStatusCodes)) break

            if (keyRotator != null && keyRotator.hasMultipleKeys && !isKeyRotationError(e)) {
                keyRotator.rotate()
            }

            val exponentialDelay = baseDelayMs * (1L shl (attempt - 1))
            val cappedDelay = min(exponentialDelay, maxDelayMs)
            val jitter = Random.nextLong(0, cappedDelay / 4 + 1)
            val totalDelay = cappedDelay + jitter

            onRetry?.invoke(attempt, totalDelay, e)
            delay(totalDelay)
        }
    }
    throw lastException ?: Exception("Retry failed after $effectiveMaxAttempts attempts")
}

private val KEY_ROTATION_STATUS_CODES = setOf(401, 402, 403, 429)

private val QUOTA_OR_AUTH_KEYWORDS = listOf(
    "1113",
    "余额",
    "额度",
    "欠费",
    "insufficient",
    "quota",
    "exceeded",
    "exhausted",
    "billing",
    "credit",
    "invalid api key",
    "invalid_api_key",
    "unauthorized",
)

private fun isQuotaOrAuthError(e: Exception): Boolean {
    if (e is AiHttpException && e.statusCode in setOf(401, 402, 403)) return true
    val msg = e.message?.lowercase().orEmpty()
    return QUOTA_OR_AUTH_KEYWORDS.any { it in msg }
}

private fun isKeyRotationError(e: Exception): Boolean {
    if (e is AiHttpException && e.statusCode in KEY_ROTATION_STATUS_CODES) return true
    if (isQuotaOrAuthError(e)) return true
    val msg = e.message?.lowercase().orEmpty()
    return "http 429" in msg || "429:" in msg || "rate limit" in msg || "too many requests" in msg
}

private fun isRetryable(e: Exception, retryableStatusCodes: Set<Int>): Boolean {
    if (e is AiHttpException) return e.statusCode in retryableStatusCodes
    val message = e.message ?: return false
    return retryableStatusCodes.any { code ->
        message.contains("HTTP $code") || message.contains("$code:")
    }
}
