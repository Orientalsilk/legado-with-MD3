package io.legado.app.help.readaloud.playback

import io.legado.app.data.entities.HttpTTS
import io.legado.app.data.repository.HttpTtsRepository
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.exception.NoStackTraceException
import io.legado.app.model.analyzeRule.AnalyzeUrl
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Response

/** 试听、实时、后台和流式朗读共用源脚本、Cookie、登录检查与源级配额。 */
class HttpTtsAudioSynthesizer(private val repository: HttpTtsRepository) {
    suspend fun synthesize(voice: ReadAloudVoice, text: String, output: File): Boolean =
        withContext(Dispatchers.IO) {
            val source = voice.engineId.toLongOrNull()?.let { repository.findById(it) }
                ?: throw NoStackTraceException("HTTP TTS 引擎不存在：${voice.engineId}")
            output.parentFile?.mkdirs()
            try {
                openStream(source, text, voice, ownerJob = currentCoroutineContext()[Job]).use { input ->
                    output.outputStream().use { target ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            target.write(buffer, 0, count)
                        }
                    }
                }
                output.length() > 0
            } catch (error: Throwable) {
                output.delete()
                currentCoroutineContext().ensureActive()
                throw error
            }
        }

    /** 调用方可能在主线程：头部校验会读 socket，必须固定在 IO 线程完成。 */
    suspend fun openStream(
        source: HttpTTS,
        text: String,
        voice: ReadAloudVoice? = null,
        emotion: String = "",
        ownerJob: Job? = null,
    ): InputStream = withContext(Dispatchers.IO) {
        openStreamOnIo(source, text, voice, emotion, ownerJob)
    }

    private suspend fun openStreamOnIo(
        source: HttpTTS,
        text: String,
        voice: ReadAloudVoice?,
        emotion: String,
        ownerJob: Job?,
    ): InputStream {
        require(voice == null ||
            (voice.engineType == ReadAloudVoice.ENGINE_HTTP && voice.engineId == source.id.toString())) {
            "HTTP TTS 音色与源不匹配"
        }
        val quota = HttpTtsSynthesisLimiter.shared.acquire(source.id.toString(), source.synthesisThreadCount)
        val activeCall = AtomicReference<Call?>()
        // 取消 Call 会打断 socket；不能在读取线程之外关闭 Okio 的响应体。
        val cancellation = ownerJob?.let { owner ->
            CoroutineScope(owner + Dispatchers.Unconfined).launch(start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally {
                    if (!owner.isActive) activeCall.get()?.cancel()
                    quota.close()
                }
            }
        }
        var response: Response? = null
        var ownedStream: InputStream? = null
        return try {
            currentCoroutineContext().ensureActive()
            val catalog = HttpTtsEmotionMapper.parseCatalog(voice?.emotionCatalogJson).ifEmpty {
                HttpTtsEmotionMapper.parseCatalog(repository.getEmotionCatalog(source.id.toString()))
            }
            val mapped = HttpTtsEmotionMapper.map(emotion, catalog)
            val tone = voice?.speakerId.orEmpty()
            val analyze = AnalyzeUrl(
                source.url,
                speakText = text,
                speakSpeed = (source.speed ?: 5) + 5,
                currentToneID = tone,
                currentSpeakerName = if (tone.isBlank()) "" else voice?.displayName.orEmpty(),
                currentEmotionName = mapped.emotionName,
                currentEmotionTag = mapped.emotionTag,
                source = source,
                readTimeout = HTTP_TTS_STREAM_READ_TIMEOUT_MS,
                callTimeout = HTTP_TTS_STREAM_CALL_TIMEOUT_MS,
                coroutineContext = currentCoroutineContext(),
            )
            var audioResponse = analyze.getResponseAwait { call ->
                activeCall.set(call)
                if (ownerJob?.isActive == false) call.cancel()
            }
            response = audioResponse
            source.loginCheckJs?.takeIf { it.isNotBlank() }?.let { script ->
                val checked = analyze.evalJS(script, audioResponse) as Response
                if (checked !== audioResponse && checked.body !== audioResponse.body) audioResponse.close()
                audioResponse = checked
                response = checked
            }
            currentCoroutineContext().ensureActive()
            audioResponse.headers["Content-Type"]?.substringBefore(';')?.let { contentType ->
                val expected = source.contentType
                if (contentType == "application/json" || contentType.startsWith("text/") ||
                    (!expected.isNullOrBlank() && !contentType.matches(expected.toRegex()))) {
                    throw NoStackTraceException("TTS服务器返回错误：${readBoundedTtsErrorBody(audioResponse)}")
                }
            }
            val input = audioResponse.body.byteStream()
            // Avoid closing the underlying response/quota during GuardedTtsAudioInputStream's ID3 peek on short (<10B) audio.
            val headerValidating = AtomicBoolean(true)
            val stream = object : FilterInputStream(input) {
                private val closed = AtomicBoolean()
                override fun close() {
                    if (closed.compareAndSet(false, true)) try {
                        audioResponse.close()
                    } finally {
                        quota.close()
                        cancellation?.cancel()
                    }
                }
                override fun available(): Int =
                    if (closed.get()) 0 else try { input.available() } catch (_: java.io.IOException) { 0 }
                override fun read(): Int = if (closed.get()) -1 else consume { input.read() }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    if (closed.get()) -1 else consume { input.read(buffer, offset, length) }

                private inline fun consume(read: () -> Int): Int = try {
                    read().also { if (it < 0 && !headerValidating.get()) close() }
                } catch (error: Throwable) {
                    close()
                    throw error
                }
            }
            val guardedStream = try {
                GuardedTtsAudioInputStream(stream).also { headerValidating.set(false) }
            } catch (guardError: Throwable) {
                stream.close()
                throw guardError
            }
            ownedStream = guardedStream
            currentCoroutineContext().ensureActive()
            guardedStream
        } catch (error: Throwable) {
            try { ownedStream?.close() ?: response?.close() } finally {
                cancellation?.cancel()
                quota.close()
            }
            currentCoroutineContext().ensureActive()
            throw error
        }
    }
}

private const val HTTP_TTS_ERROR_BODY_PREVIEW_BYTES = 8 * 1024

private fun readBoundedTtsErrorBody(response: Response): String {
    val buffer = ByteArray(1024)
    val output = java.io.ByteArrayOutputStream()
    response.body.byteStream().use { input ->
        while (output.size() < HTTP_TTS_ERROR_BODY_PREVIEW_BYTES) {
            val limit = minOf(buffer.size, HTTP_TTS_ERROR_BODY_PREVIEW_BYTES - output.size())
            val count = input.read(buffer, 0, limit)
            if (count < 0) break
            output.write(buffer, 0, count)
        }
    }
    val charset = response.body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
    return output.toByteArray().toString(charset)
}

internal fun httpTtsAudioCacheSourceKey(source: HttpTTS, voice: ReadAloudVoice, emotion: String): String {
    // 保留旧默认音色在默认合成语速下的离线缓存。
    if (voice.speakerId.isBlank() && emotion.isBlank() && (source.speed == null || source.speed == 5) &&
        HttpTtsEmotionMapper.parseCatalog(voice.emotionCatalogJson).isEmpty()) {
        return source.url
    }
    return "http:${voice.id}:${voice.revision}:${source.id}:${voice.speakerId}:$emotion:" +
        "${HttpTtsEmotionMapper.VERSION}:${voice.emotionCatalogJson}:${source.speed}:${source.lastUpdateTime}:" +
        "${source.header}:${source.jsLib}:${source.url}"
}

/**
 * 流式朗读不能让一个无响应的 TTS 源占住 ExoPlayer 读取线程数分钟。
 * 保留原有 5 分钟首包/读取窗口，避免 MultiTTS 转发、云端排队等慢源被提前判死；
 * 整段响应另由 10 分钟总时限兜底。
 */
internal const val HTTP_TTS_STREAM_READ_TIMEOUT_MS = 20_000L

/** 保留较长的整段响应窗口；单句合成可能需要持续传输数分钟。 */
internal const val HTTP_TTS_STREAM_CALL_TIMEOUT_MS = 45_000L

/** 连接拒绝通常是快速失败，可重试一次；读取超时不重试，避免每次等待叠加。 */
internal const val HTTP_TTS_STREAM_OPEN_RETRY_LIMIT = 1

internal fun shouldRetryHttpTtsStreamOpen(error: Throwable, retryCount: Int): Boolean =
    retryCount < HTTP_TTS_STREAM_OPEN_RETRY_LIMIT && error is java.net.ConnectException
