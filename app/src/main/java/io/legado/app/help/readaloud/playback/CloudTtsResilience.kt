package io.legado.app.help.readaloud.playback

import io.legado.app.domain.model.readaloud.CloudTtsAudio
import io.legado.app.domain.model.readaloud.CloudTtsEngine
import io.legado.app.domain.model.readaloud.CloudTtsProviderType
import io.legado.app.domain.model.readaloud.CloudTtsSynthesisRequest
import io.legado.app.domain.model.readaloud.CloudTtsVoiceDescriptor
import io.legado.app.help.readaloud.online.EngineHealthMonitor
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 从 MultiTTS CloudAiTtsEngine 迁移的云 TTS 传输增强：
 * - 同一引擎支持多行/逗号分隔的多 Key，失败自动切 Key；
 * - 每个引擎独立并发上限与退避重试；
 * - 复用 EngineHealthMonitor 做连续失败熔断和半开探测；
 * - 保留阅读器原有 CloudTtsEngine/Room/凭据加密/音频缓存/失败同池替换体系。
 */
internal data class CloudTtsCredential(val apiKey: String, val secretKey: String)

internal object CloudTtsKeyPool {
    private val nextIndex = ConcurrentHashMap<String, AtomicInteger>()

    fun credentials(engine: CloudTtsEngine): List<CloudTtsCredential> {
        val keys = splitMulti(engine.apiKey)
        val secrets = splitMulti(engine.secretKey)
        if (keys.isEmpty()) {
            return listOf(CloudTtsCredential("", secrets.firstOrNull().orEmpty()))
        }
        return keys.mapIndexed { index, key ->
            CloudTtsCredential(
                apiKey = key,
                secretKey = if (index < secrets.size) secrets[index] else secrets.firstOrNull().orEmpty(),
            )
        }
    }

    fun startIndex(engineId: String, size: Int): Int {
        if (size <= 1) return 0
        return Math.floorMod(nextIndex.computeIfAbsent(engineId) { AtomicInteger(0) }.get(), size)
    }

    fun advance(engineId: String, usedIndex: Int, size: Int) {
        if (size <= 1) return
        nextIndex.computeIfAbsent(engineId) { AtomicInteger(0) }.set((usedIndex + 1) % size)
    }

    fun promote(engineId: String, successfulIndex: Int, size: Int) {
        if (size <= 1) return
        nextIndex.computeIfAbsent(engineId) { AtomicInteger(0) }.set(successfulIndex % size)
    }

    private fun splitMulti(raw: String): List<String> =
        raw.split('\n', '\r', ',', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
}

internal data class CloudTtsTransportOptions(
    val maxConcurrency: Int = 2,
    val maxAttempts: Int = 2,
    val retryBackoffMs: Long = 300L,
) {
    companion object {
        fun parse(optionsJson: String): CloudTtsTransportOptions {
            val json = runCatching { JSONObject(optionsJson) }.getOrNull() ?: return CloudTtsTransportOptions()
            return CloudTtsTransportOptions(
                maxConcurrency = json.optInt("maxConcurrency", 2).coerceIn(1, 16),
                maxAttempts = json.optInt("maxAttempts", 2).coerceIn(1, 6),
                retryBackoffMs = json.optLong("retryBackoffMs", 300L).coerceIn(0L, 5_000L),
            )
        }
    }
}

internal class CloudTtsConcurrencyLimiter {
    private data class Holder(val permits: Int, val semaphore: Semaphore)

    private val holders = ConcurrentHashMap<String, Holder>()

    fun acquire(engineId: String, maxConcurrency: Int): Semaphore {
        val holder = holders.compute(engineId) { _, old ->
            if (old != null && old.permits == maxConcurrency) old
            else Holder(maxConcurrency, Semaphore(maxConcurrency, true))
        }!!
        try {
            if (!holder.semaphore.tryAcquire(30, TimeUnit.SECONDS)) {
                throw IOException("云端 TTS 并发已满，等待超时")
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("云端 TTS 等待并发许可被中断", e)
        }
        return holder.semaphore
    }
}

internal class ResilientCloudTtsProvider(
    private val delegate: CloudTtsProvider,
    private val limiter: CloudTtsConcurrencyLimiter = sharedLimiter,
) : CloudTtsProvider {
    override val type: CloudTtsProviderType = delegate.type

    override fun fetchVoices(engine: CloudTtsEngine): List<CloudTtsVoiceDescriptor> {
        val credential = CloudTtsKeyPool.credentials(engine).firstOrNull()
            ?: CloudTtsCredential("", "")
        return delegate.fetchVoices(engine.copy(apiKey = credential.apiKey, secretKey = credential.secretKey))
    }

    override fun synthesize(
        engine: CloudTtsEngine,
        request: CloudTtsSynthesisRequest,
    ): CloudTtsAudio {
        val options = CloudTtsTransportOptions.parse(engine.optionsJson)
        val credentials = CloudTtsKeyPool.credentials(engine)
        val healthKey = healthKey(engine)
        val owner = Any()
        val semaphore = limiter.acquire(engine.id, options.maxConcurrency)
        var success = false
        var recorded = false
        try {
            if (!EngineHealthMonitor.tryAcquireRequest(healthKey, owner)) {
                val remain = EngineHealthMonitor.getRemainingCooldownSeconds(healthKey)
                throw IOException("${engine.name} 熔断冷却中 (${remain}s)")
            }
            val start = CloudTtsKeyPool.startIndex(engine.id, credentials.size)
            var last: Throwable? = null
            for (offset in credentials.indices) {
                val index = (start + offset) % credentials.size
                val credential = credentials[index]
                val attemptEngine = engine.copy(
                    apiKey = credential.apiKey,
                    secretKey = credential.secretKey,
                )
                var attempt = 0
                while (attempt < options.maxAttempts) {
                    attempt++
                    try {
                        val startedAt = System.currentTimeMillis()
                        val audio = delegate.synthesize(attemptEngine, request)
                        EngineHealthMonitor.recordSuccess(
                            healthKey,
                            System.currentTimeMillis() - startedAt,
                            owner,
                        )
                        CloudTtsKeyPool.promote(engine.id, index, credentials.size)
                        success = true
                        recorded = true
                        return audio
                    } catch (t: Throwable) {
                        last = t
                        if (!isRetryable(t) || attempt >= options.maxAttempts) break
                        sleepBackoff(options.retryBackoffMs, attempt)
                    }
                }
                if (!shouldTryNextKey(last)) break
                CloudTtsKeyPool.advance(engine.id, index, credentials.size)
            }
            val error = last ?: IllegalStateException("${engine.name} 没有可用凭证")
            recordFailureOnce(healthKey, owner, error)
            recorded = true
            throw error
        } catch (t: Throwable) {
            if (!success) {
                if (EngineHealthMonitor.isBenignFailure(t.message)) {
                    EngineHealthMonitor.releaseProbe(healthKey, owner)
                } else if (!recorded) {
                    recordFailureOnce(healthKey, owner, t)
                }
            }
            throw t
        } finally {
            semaphore.release()
        }
    }

    private fun recordFailureOnce(healthKey: String, owner: Any, error: Throwable) {
        EngineHealthMonitor.recordFailure(
            healthKey,
            error.message ?: error.javaClass.simpleName,
            owner,
        )
    }

    private fun sleepBackoff(baseMs: Long, attempt: Int) {
        val wait = baseMs * attempt
        if (wait <= 0L) return
        try {
            Thread.sleep(wait.coerceAtMost(2_000L))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("云端 TTS 重试等待被中断", e)
        }
    }

    companion object {
        private val sharedLimiter = CloudTtsConcurrencyLimiter()

        fun healthKey(engine: CloudTtsEngine): String =
            "cloud:${engine.provider.storageValue}:${engine.id}"

        internal fun isRetryable(error: Throwable): Boolean {
            if (error is InterruptedException) return false
            if (EngineHealthMonitor.isBenignFailure(error.message)) return false
            val status = httpStatus(error.message)
            if (status != null) {
                return status == 401 || status == 403 || status == 408 || status == 409 ||
                    status == 425 || status == 429 || status >= 500
            }
            if (error !is IOException) return false
            val m = error.message.orEmpty().lowercase()
            return m.contains("timeout") || m.contains("timed out") || m.contains("超时") ||
                m.contains("connection") || m.contains("socket") || m.contains("eof") ||
                m.contains("reset") || m.contains("unexpected end") || m.contains("refused") ||
                m.contains("unreachable") || m.contains("network")
        }

        internal fun shouldTryNextKey(error: Throwable?): Boolean {
            if (error == null) return false
            if (EngineHealthMonitor.isBenignFailure(error.message)) return false
            val status = httpStatus(error.message)
            if (status != null) {
                if (status in 400..499 && status != 401 && status != 403 && status != 408 &&
                    status != 409 && status != 425 && status != 429
                ) return false
                return status == 401 || status == 403 || status == 429 || status >= 500 || status == 408
            }
            return isRetryable(error)
        }

        private fun httpStatus(message: String?): Int? {
            if (message.isNullOrBlank()) return null
            return Regex("""(?:HTTP\s*|status[=: ]+|code[=: ]+)([4-5]\d{2})""", RegexOption.IGNORE_CASE)
                .find(message)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }
    }
}