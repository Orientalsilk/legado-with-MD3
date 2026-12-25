package io.legado.app.help.readaloud.playback

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import io.legado.app.constant.AppLog
import io.legado.app.domain.model.readaloud.CloudTtsAudio
import io.legado.app.domain.model.readaloud.CloudTtsSynthesisRequest
import io.legado.app.domain.model.readaloud.CloudTtsVoiceDescriptor
import splitties.init.appCtx
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference

/**
 * 随 APK 内置的离线 TTS 引擎（sherpa-onnx + VITS 中文多发音人模型）。
 *
 * 不依赖网络、不依赖系统 TTS、也不依赖 MultiTTS 外部语音包目录：
 * native 库由 sherpa-onnx AAR 打包，模型与词典放在 assets/offline_tts/ 下。
 * 首次合成时按需加载模型，之后复用同一实例；合成调用串行化，避免并发访问同一 native 指针。
 */
internal object LocalOfflineTtsEngine {

    private const val ASSET_ROOT = "offline_tts"
    const val MODEL_NAME = "vits-icefall-zh-aishell3"
    private const val MODEL_DIR = "$ASSET_ROOT/$MODEL_NAME"
    private const val MODEL_FILE = "$MODEL_DIR/model.onnx"
    private const val LEXICON_FILE = "$MODEL_DIR/lexicon.txt"
    private const val TOKENS_FILE = "$MODEL_DIR/tokens.txt"

    data class LocalOfflineVoice(
        val speakerId: Int,
        val id: String,
        val displayName: String,
        val gender: String,
    )

    /**
     * 只收录能确认性别的 AISHELL-3 发音人，保证离线兜底时男女角色不会串音。
     * speaker id 对应 model 的 speakers.txt（从 0 开始）；0005/0033 为女声，0073/0241 为男声。
     */
    val voices: List<LocalOfflineVoice> = listOf(
        LocalOfflineVoice(0, "0", "离线女声·清亮", "female"),
        LocalOfflineVoice(6, "6", "离线女声·温柔", "female"),
        LocalOfflineVoice(10, "10", "离线男声·沉稳", "male"),
        LocalOfflineVoice(21, "21", "离线男声·磁性", "male"),
    )

    fun descriptors(): List<CloudTtsVoiceDescriptor> = voices.map { voice ->
        CloudTtsVoiceDescriptor(
            id = voice.id,
            displayName = voice.displayName,
            locale = "zh-CN",
            gender = voice.gender,
            sampleRate = 16000,
        )
    }

    fun genderOfVoiceId(voiceId: String): String =
        voices.firstOrNull { it.id == voiceId }?.gender.orEmpty()

    private val engineRef = AtomicReference<OfflineTts?>()
    private val initLock = Any()
    private val synthLock = Any()

    fun synthesize(request: CloudTtsSynthesisRequest): CloudTtsAudio {
        require(request.text.isNotBlank()) { "内置离线引擎的朗读文本不能为空" }
        val tts = ensureEngine() ?: error("内置离线引擎初始化失败：模型资源缺失或当前 ABI 不兼容")
        val speaker = request.voiceId.toIntOrNull()?.coerceIn(0, (tts.numSpeakers() - 1).coerceAtLeast(0)) ?: 0
        val speed = request.speed.takeIf { it.isFinite() }?.coerceIn(0.5f, 2.0f) ?: 1f
        val audio = synchronized(synthLock) {
            tts.generate(request.text, speaker, speed)
        }
        require(audio.samples.isNotEmpty()) { "内置离线引擎没有返回音频" }
        return CloudTtsAudio(
            bytes = floatSamplesToWav(audio.samples, audio.sampleRate),
            format = "wav",
            sampleRate = audio.sampleRate,
        )
    }

    private fun ensureEngine(): OfflineTts? {
        engineRef.get()?.let { return it }
        synchronized(initLock) {
            engineRef.get()?.let { return it }
            return try {
                val context = appCtx
                checkAsset(context, MODEL_FILE)
                checkAsset(context, LEXICON_FILE)
                checkAsset(context, TOKENS_FILE)
                val config = OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        vits = OfflineTtsVitsModelConfig(
                            model = MODEL_FILE,
                            lexicon = LEXICON_FILE,
                            tokens = TOKENS_FILE,
                        ),
                        numThreads = 2,
                        debug = false,
                        provider = "cpu",
                    ),
                    maxNumSentences = 1,
                    silenceScale = 0.2f,
                )
                val tts = OfflineTts(assetManager = context.assets, config = config)
                AppLog.put("内置离线引擎已加载：${MODEL_NAME}，发音人数=${tts.numSpeakers()}")
                engineRef.set(tts)
                tts
            } catch (t: Throwable) {
                AppLog.put("内置离线引擎初始化失败：${t.message ?: t.javaClass.simpleName}", t)
                null
            }
        }
    }

    private fun checkAsset(context: Context, path: String) {
        val parent = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val children = context.assets.list(parent).orEmpty()
        check(children.contains(name)) { "缺少离线语音模型资源：$path" }
    }

    private fun floatSamplesToWav(samples: FloatArray, sampleRate: Int): ByteArray {
        val pcm = ByteArray(samples.size * 2)
        val buffer = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in samples) {
            val value = (sample.coerceIn(-1f, 1f) * 32767f).toInt()
            buffer.putShort(value.toShort())
        }
        return pcm16MonoToWav(pcm, sampleRate.coerceAtLeast(8000))
    }
}