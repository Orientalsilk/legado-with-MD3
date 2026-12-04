package io.legado.app.help.readaloud.playback

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.speech.tts.UtteranceProgressListener
import io.legado.app.constant.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.uuid.Uuid

/** 单次整句合成文件的等待上限：引擎不按约定回调时用它兜底。 */
private const val SYNTHESIZE_TIMEOUT_MS = 45_000L

/**
 * 引擎初始化的等待上限。
 *
 * `TextToSpeech.OnInitListener` 不保证一定回调：引擎没装、被系统杀掉、初始化崩溃时
 * 回调永远不来。这一段原来没有上限，于是它会一直握着 [SystemTtsFileSynthesizer] 的串行锁，
 * 后面每一句都堵在 `mutex.withLock` 上——听书下载的 `awaitAll` 永远不返回，
 * 进度停在第一句、界面表现为整章卡死。
 */
private const val ENGINE_INIT_TIMEOUT_MS = 10_000L

/** Serializes Android TTS file synthesis and reuses the active engine between adjacent cues. */
class SystemTtsFileSynthesizer(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private var tts: TextToSpeech? = null
    private var activeEngine = ""
    private var voiceCatalog: Set<Voice>? = null

    suspend fun isNetworkVoice(engine: String, voiceName: String): Boolean = mutex.withLock {
        if (voiceName.isBlank()) return@withLock false
        if (voiceName.startsWith("cloud_", ignoreCase = true)) return@withLock true
        val instance = ensureEngine(engine) ?: return@withLock false
        catalog(instance).firstOrNull { it.name == voiceName }?.isNetworkConnectionRequired == true
    }

    suspend fun isVoiceMissing(engine: String, voiceName: String): Boolean = mutex.withLock {
        if (voiceName.isBlank()) return@withLock false
        val instance = ensureEngine(engine) ?: return@withLock false
        val voices = catalog(instance)
        voices.isNotEmpty() && voices.none { it.name == voiceName }
    }

    suspend fun synthesize(
        engine: String,
        voiceName: String,
        text: String,
        output: File,
        speechRate: Float,
        pitch: Float = 1f,
    ): Boolean = mutex.withLock {
        val instance = ensureEngine(engine)
            ?: return@withLock fail(engine, voiceName, "引擎起不来（初始化失败）")
        if (voiceName.isNotBlank()) {
            val voices = catalog(instance)
            val voice = voices.firstOrNull { it.name == voiceName } ?: return@withLock fail(
                engine, voiceName, "这个音色不在引擎的音色表里（枚举到 ${voices.size} 个）",
            )
            if (instance.setVoice(voice) == TextToSpeech.ERROR) {
                return@withLock fail(engine, voiceName, "引擎拒绝切到这个音色")
            }
        }
        output.parentFile?.mkdirs()
        if (output.exists()) output.delete()
        val utteranceId = "legado-file-${Uuid.random()}"
        // 引擎不按约定回调时（合成请求发出去就再无 onStart/onDone/onError）这一句会一直占着
        // 串行锁，整段朗读停在这儿不动。给一次合成设上限，到点按合成失败处理：这一句换成
        // 无声音频，下一句照旧。
        val synthesized = withTimeoutOrNull(SYNTHESIZE_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                instance.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(completedId: String?) {
                        if (completedId == utteranceId && continuation.isActive) {
                            val written = output.exists() && output.length() > 0
                            if (!written) {
                                fail(engine, voiceName, "引擎说合成完了，但没写出文件")
                            }
                            continuation.resume(written)
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(failedId: String?) {
                        if (failedId == utteranceId && continuation.isActive) {
                            fail(engine, voiceName, "引擎回调 onError（未带错误码）")
                            continuation.resume(false)
                        }
                    }

                    @Suppress("DEPRECATION")
                    override fun onError(failedId: String?, errorCode: Int) {
                        if (failedId == utteranceId) {
                            fail(engine, voiceName, "引擎报错 errorCode=$errorCode")
                            if (continuation.isActive) continuation.resume(false)
                        }
                    }
                })
                if (instance.setSpeechRate(speechRate) == TextToSpeech.ERROR ||
                    instance.setPitch(pitch) == TextToSpeech.ERROR
                ) {
                    fail(engine, voiceName, "引擎拒绝设置语速/音高")
                    continuation.resume(false)
                    return@suspendCancellableCoroutine
                }
                val result = instance.synthesizeToFile(text, null, output, utteranceId)
                if (result == TextToSpeech.ERROR && continuation.isActive) {
                    fail(engine, voiceName, "synthesizeToFile 直接返回 ERROR")
                    continuation.resume(false)
                }
                continuation.invokeOnCancellation { instance.stop() }
            }
        } ?: fail(engine, voiceName, "引擎 ${SYNTHESIZE_TIMEOUT_MS / 1000} 秒没有回调")
        if (synthesized && !postProcessAndValidateWav(engine, voiceName, output)) {
            output.delete()
            return@withLock false
        }
        return@withLock synthesized
    }

    /**
     * 校验系统引擎写出的 WAV 是否为“假成功全静音”（常见于 MultiTTS 云端音色超时/限流后
     * 正常回调 onDone 却写出全 0 PCM 数据），同时对 16-bit PCM WAV 首尾各做 5ms 极短线性淡入/淡出。
     */
    private fun postProcessAndValidateWav(engine: String, voiceName: String, file: File): Boolean {
        if (!file.isFile || file.length() <= 44L) {
            return fail(engine, voiceName, "引擎写出空音频文件（${file.length()} 字节）")
        }
        var isSilentPcm = false
        var silentDataBytes = 0L
        runCatching {
            RandomAccessFile(file, "rw").use { raf ->
                val riff = ByteArray(12)
                raf.readFully(riff)
                if (riff[0] != 'R'.code.toByte() || riff[1] != 'I'.code.toByte() ||
                    riff[2] != 'F'.code.toByte() || riff[3] != 'F'.code.toByte() ||
                    riff[8] != 'W'.code.toByte() || riff[9] != 'A'.code.toByte() ||
                    riff[10] != 'V'.code.toByte() || riff[11] != 'E'.code.toByte()
                ) return@runCatching

                var audioFormat = 0
                var channels = 0
                var sampleRate = 0
                var bitsPerSample = 0
                var dataOffset = -1L
                var dataSize = 0L
                val fileLen = raf.length()
                val chunkHeader = ByteArray(8)

                while (raf.filePointer + 8 <= fileLen) {
                    raf.readFully(chunkHeader)
                    val bb = ByteBuffer.wrap(chunkHeader).order(ByteOrder.LITTLE_ENDIAN)
                    val chunkId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                    val chunkSize = bb.getInt(4).toLong() and 0xFFFFFFFFL
                    val payloadPos = raf.filePointer
                    if (payloadPos + chunkSize > fileLen) break
                    when (chunkId) {
                        "fmt " -> if (chunkSize >= 16) {
                            val fmt = ByteArray(16)
                            raf.readFully(fmt)
                            val fbb = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                            audioFormat = fbb.getShort(0).toInt() and 0xFFFF
                            channels = fbb.getShort(2).toInt() and 0xFFFF
                            sampleRate = fbb.getInt(4)
                            bitsPerSample = fbb.getShort(14).toInt() and 0xFFFF
                        }
                        "data" -> {
                            dataOffset = payloadPos
                            dataSize = chunkSize
                            break
                        }
                    }
                    val nextPos = payloadPos + chunkSize + (chunkSize and 1L)
                    if (nextPos <= payloadPos || nextPos > fileLen) break
                    raf.seek(nextPos)
                }

                if (dataOffset >= 0L && dataSize == 0L) {
                    isSilentPcm = true
                    silentDataBytes = 0L
                    return@runCatching
                }
                if (audioFormat != 1 || bitsPerSample != 16 || channels !in 1..2 ||
                    sampleRate !in 8_000..192_000 || dataOffset < 0L
                ) return@runCatching

                val frameBytes = channels * 2
                val totalFrames = (dataSize / frameBytes).toInt()
                if (totalFrames < 4) {
                    isSilentPcm = true
                    silentDataBytes = dataSize
                    return@runCatching
                }

                // 扫描 PCM data 是否全为静音（abs(sample) <= 8）；命中任意有效采样即提前退出
                raf.seek(dataOffset)
                val scanBuf = ByteArray(8192)
                var scanned = 0L
                var hasAudio = false
                while (scanned < dataSize && !hasAudio) {
                    val toRead = minOf(scanBuf.size.toLong(), dataSize - scanned).toInt()
                    val read = raf.read(scanBuf, 0, toRead)
                    if (read <= 0) break
                    val usable = read and 1.inv()
                    val sbb = ByteBuffer.wrap(scanBuf, 0, usable).order(ByteOrder.LITTLE_ENDIAN)
                    var pos = 0
                    while (pos + 1 < usable) {
                        val sample = sbb.getShort(pos).toInt()
                        if (sample > 8 || sample < -8) {
                            hasAudio = true
                            break
                        }
                        pos += 2
                    }
                    scanned += read
                }
                if (!hasAudio) {
                    isSilentPcm = true
                    silentDataBytes = dataSize
                    return@runCatching
                }
                val fadeFrames = minOf(((sampleRate * 5L) / 1000L).toInt().coerceAtLeast(1), totalFrames / 2)
                val fadeBytes = fadeFrames * frameBytes

                // 首部 5ms 线性淡入
                val head = ByteArray(fadeBytes)
                raf.seek(dataOffset)
                raf.readFully(head)
                val headBuf = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
                for (frame in 0 until fadeFrames) {
                    val gain = frame.toFloat() / fadeFrames
                    for (ch in 0 until channels) {
                        val idx = (frame * channels + ch) * 2
                        val scaled = (headBuf.getShort(idx) * gain).toInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        headBuf.putShort(idx, scaled)
                    }
                }
                raf.seek(dataOffset)
                raf.write(head)

                // 尾部 5ms 线性淡出
                val tailOffset = dataOffset + (totalFrames - fadeFrames).toLong() * frameBytes
                val tail = ByteArray(fadeBytes)
                raf.seek(tailOffset)
                raf.readFully(tail)
                val tailBuf = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
                for (frame in 0 until fadeFrames) {
                    val gain = (fadeFrames - 1 - frame).toFloat() / fadeFrames
                    for (ch in 0 until channels) {
                        val idx = (frame * channels + ch) * 2
                        val scaled = (tailBuf.getShort(idx) * gain).toInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        tailBuf.putShort(idx, scaled)
                    }
                }
                raf.seek(tailOffset)
                raf.write(tail)
            }
        }
        if (isSilentPcm) {
            return fail(engine, voiceName, "引擎回调成功但写出全静音 WAV（${silentDataBytes} 字节）")
        }
        return true
    }

    /**
     * 合成失败要说得出为什么失败。
     *
     * 失败的那一句会被换成无声占位音频，用户听到的只是「这一句没读」，除此之外没有任何
     * 线索；不写清原因就只能靠猜。日志不挑引擎：猜错引擎比猜错代码更浪费时间。
     */
    private fun fail(engine: String, voiceName: String, reason: String): Boolean {
        AppLog.put(
            "系统引擎文件合成失败：$reason\n引擎：$engine 音色：${voiceName.ifBlank { "(默认)" }}"
        )
        return false
    }

    suspend fun close() = withContext(Dispatchers.Main.immediate) {
        tts?.stop()
        tts?.shutdown()
        tts = null
        activeEngine = ""
        voiceCatalog = null
    }

    private fun catalog(instance: TextToSpeech): Set<Voice> {
        voiceCatalog?.let { return it }
        val loaded = runCatching { instance.voices }.getOrNull().orEmpty()
        if (loaded.isNotEmpty()) voiceCatalog = loaded
        return loaded
    }

    private suspend fun ensureEngine(engine: String): TextToSpeech? {
        if (tts != null && activeEngine == engine) return tts
        close()
        // 超时按「引擎起不来」处理：这一句记失败，下一句还会再试一次，
        // 但不能因为一次没有回调就把整章（乃至整个下载任务）挂在这里。
        val instance = withTimeoutOrNull(ENGINE_INIT_TIMEOUT_MS) {
            withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine { continuation ->
                    lateinit var creating: TextToSpeech
                    val listener = TextToSpeech.OnInitListener { status ->
                        if (!continuation.isActive) return@OnInitListener
                        if (status == TextToSpeech.SUCCESS) {
                            tts = creating
                            activeEngine = engine
                            voiceCatalog = null
                            continuation.resume(creating)
                        } else {
                            creating.shutdown()
                            continuation.resume(null)
                        }
                    }
                    creating = if (engine.isBlank()) {
                        TextToSpeech(appContext, listener)
                    } else {
                        TextToSpeech(appContext, listener, engine)
                    }
                    continuation.invokeOnCancellation { creating.shutdown() }
                }
            }
        }
        if (instance == null) {
            fail(engine, "", "引擎 ${ENGINE_INIT_TIMEOUT_MS / 1000} 秒没有初始化回调")
        }
        return instance
    }
}
