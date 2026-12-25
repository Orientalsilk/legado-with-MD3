package io.legado.app.help.readaloud.playback

import android.content.Context
import io.legado.app.domain.model.readaloud.CloudTtsAudio
import io.legado.app.domain.model.readaloud.CloudTtsEngine
import io.legado.app.domain.model.readaloud.CloudTtsProviderType
import io.legado.app.domain.model.readaloud.CloudTtsSynthesisRequest
import io.legado.app.domain.model.readaloud.CloudTtsVoiceDescriptor
import io.legado.app.domain.model.readaloud.profile
import io.legado.app.help.readaloud.online.BdoTtsClient
import io.legado.app.help.readaloud.online.CloudAudioDecoder
import io.legado.app.help.readaloud.online.EdgeFreeTtsClient
import io.legado.app.help.readaloud.online.OnlineEngine
import io.legado.app.help.readaloud.online.OnlineSpeaker
import io.legado.app.help.readaloud.online.TtsStreamSink
import io.legado.app.help.readaloud.online.VolcTranslateTtsClient
import io.legado.app.help.readaloud.online.XfPeiyinTtsClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import splitties.init.appCtx
import java.io.ByteArrayOutputStream

internal class OpenAiCompatCloudTtsProvider : CloudTtsProvider {
    override val type = CloudTtsProviderType.OpenAiCompat

    override fun fetchVoices(engine: CloudTtsEngine): List<CloudTtsVoiceDescriptor> =
        OpenAiCloudTtsProvider().fetchVoices(engine)

    override fun synthesize(
        engine: CloudTtsEngine,
        request: CloudTtsSynthesisRequest,
    ): CloudTtsAudio {
        val baseUrl = engine.baseUrl.trim().trimEnd('/')
        require(baseUrl.isNotBlank()) { "OpenAI 兼容协议必须填写 Base URL" }
        require(request.voiceId.isNotBlank()) { "OpenAI 兼容音色不能为空" }
        require(request.speed.isFinite() && request.speed in 0.25f..4f) {
            "OpenAI 兼容 TTS 速度必须在 0.25 到 4.0 之间"
        }
        val format = request.format.lowercase().ifBlank { "wav" }
        require(format in FORMATS) { "OpenAI 兼容 TTS 不支持音频格式：$format" }
        val model = engine.model.trim().ifBlank { "default" }
        val instructions = listOfNotNull(
            request.style.takeIf(String::isNotBlank),
            request.instructions.takeIf(String::isNotBlank),
        ).joinToString(" ")
        val body = JSONObject().apply {
            put("model", model)
            put("input", request.text)
            if (request.voiceId.startsWith("voice_")) {
                put("voice", JSONObject().put("id", request.voiceId))
            } else {
                put("voice", request.voiceId)
            }
            put("response_format", format)
            put("speed", request.speed.toDouble())
            if (instructions.isNotBlank() && !model.startsWith("tts-1")) {
                put("instructions", instructions)
            }
        }
        val endpoint = if (baseUrl.endsWith("/audio/speech")) baseUrl else "$baseUrl/audio/speech"
        val builder = Request.Builder()
            .url(endpoint)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
        if (engine.apiKey.isNotBlank()) {
            builder.header("Authorization", "Bearer ${engine.apiKey}")
        }
        return cloudTtsHttpClient.newCall(builder.build()).execute().use { response ->
            val bytes = response.requireCloudTtsSuccessful("OpenAI 兼容 TTS").body.bytes()
            require(bytes.isNotEmpty()) { "OpenAI 兼容 TTS 没有返回音频数据" }
            CloudTtsAudio(bytes, format)
        }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json".toMediaType()
        val FORMATS = setOf("mp3", "opus", "aac", "flac", "wav", "pcm")
    }
}

internal class FishAudioCloudTtsProvider : CloudTtsProvider {
    override val type = CloudTtsProviderType.FishAudio

    override fun fetchVoices(engine: CloudTtsEngine): List<CloudTtsVoiceDescriptor> = listOf(
        CloudTtsVoiceDescriptor("s3-pro-free", "Fish Audio 默认音色"),
        CloudTtsVoiceDescriptor("speech-02-hd", "Fish Audio HD"),
    )

    override fun synthesize(
        engine: CloudTtsEngine,
        request: CloudTtsSynthesisRequest,
    ): CloudTtsAudio {
        require(engine.apiKey.isNotBlank()) { "Fish Audio API Key 不能为空" }
        val baseUrl = engine.baseUrl.trim().ifBlank { DEFAULT_BASE_URL }.trimEnd('/')
        val endpoint = if (baseUrl.endsWith("/tts")) baseUrl else "$baseUrl/tts"
        val format = request.format.lowercase().let {
            if (it in FORMATS) it else "wav"
        }
        val body = JSONObject().apply {
            put("text", request.text)
            put("format", format)
            put("prosody", JSONObject()
                .put("speed", request.speed.coerceIn(0.5f, 2f).toDouble())
                .put("volume", 0))
            if (request.voiceId.isNotBlank()) {
                put("reference_id", request.voiceId)
            }
        }
        val fishModel = engine.model.trim().ifBlank { DEFAULT_MODEL }
        val httpRequest = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${engine.apiKey}")
            .header("Content-Type", "application/json; charset=utf-8")
            .header("model", fishModel)
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return cloudTtsHttpClient.newCall(httpRequest).execute().use { response ->
            val bytes = response.requireCloudTtsSuccessful("Fish Audio").body.bytes()
            require(bytes.isNotEmpty()) { "Fish Audio 没有返回音频数据" }
            CloudTtsAudio(bytes, format)
        }
    }

    private companion object {
        const val DEFAULT_BASE_URL = "https://api.fish.audio/v1"
        const val DEFAULT_MODEL = "s3-pro-free"
        val JSON_MEDIA_TYPE = "application/json".toMediaType()
        val FORMATS = setOf("wav", "mp3", "opus", "pcm")
    }
}

internal class ZhipuCloudTtsProvider : CloudTtsProvider {
    override val type = CloudTtsProviderType.Zhipu

    override fun fetchVoices(engine: CloudTtsEngine): List<CloudTtsVoiceDescriptor> = listOf(
        CloudTtsVoiceDescriptor("tongtong", " Tongtong"),
        CloudTtsVoiceDescriptor("chuichu", "Chuichu"),
        CloudTtsVoiceDescriptor("xiaonan", "Xiaonan"),
        CloudTtsVoiceDescriptor("xiaobei", "Xiaobei"),
        CloudTtsVoiceDescriptor("xiaodong", "Xiaodong"),
        CloudTtsVoiceDescriptor("xiaohu", "Xiaohu"),
    )

    override fun synthesize(
        engine: CloudTtsEngine,
        request: CloudTtsSynthesisRequest,
    ): CloudTtsAudio {
        require(engine.apiKey.isNotBlank()) { "智谱 GLM-TTS API Key 不能为空" }
        val baseUrl = engine.baseUrl.trim().ifBlank { DEFAULT_BASE_URL }.trimEnd('/')
        val endpoint = if (baseUrl.endsWith("/audio/speech")) baseUrl else "$baseUrl/audio/speech"
        val model = engine.model.trim().ifBlank { DEFAULT_MODEL }
        val voice = request.voiceId.trim().ifBlank { DEFAULT_VOICE }
        val body = JSONObject().apply {
            put("model", model)
            put("input", request.text)
            put("voice", voice)
            put("speed", request.speed.coerceIn(0.5f, 2f).toDouble())
            put("volume", request.volume.coerceIn(0.1f, 2f).toDouble())
            put("response_format", "wav")
        }
        val httpRequest = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${engine.apiKey}")
            .header("Content-Type", "application/json; charset=utf-8")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return cloudTtsHttpClient.newCall(httpRequest).execute().use { response ->
            val bytes = response.requireCloudTtsSuccessful("智谱 GLM-TTS").body.bytes()
            require(bytes.isNotEmpty()) { "智谱 GLM-TTS 没有返回音频数据" }
            CloudTtsAudio(bytes, "wav")
        }
    }

    private companion object {
        const val DEFAULT_BASE_URL = "https://open.bigmodel.cn/api/paas/v4"
        const val DEFAULT_MODEL = "glm-tts"
        const val DEFAULT_VOICE = "tongtong"
        val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}

internal data class BuiltInOnlineVoice(
    val id: String,
    val engine: String,
    val code: String,
    val name: String,
    val gender: String,
    val age: String,
    val locale: String,
    val tags: List<String>,
    val sampleRate: Int?,
)

internal object BuiltInOnlineVoiceCatalog {
    @Volatile
    private var cached: List<BuiltInOnlineVoice>? = null

    fun all(): List<BuiltInOnlineVoice> {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val loaded = runCatching { load(appCtx) }.getOrDefault(emptyList())
            cached = loaded
            return loaded
        }
    }

    fun forEngine(assetKey: String): List<BuiltInOnlineVoice> =
        all().filter { it.engine == assetKey }

    fun find(assetKey: String, voiceId: String): BuiltInOnlineVoice? =
        forEngine(assetKey).firstOrNull { it.id == voiceId || it.code == voiceId }
            ?: forEngine(assetKey).firstOrNull()

    private fun load(context: Context): List<BuiltInOnlineVoice> {
        val raw = context.assets.open("fusion/builtin_online_voices.json")
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        val arr = JSONArray(raw)
        val result = ArrayList<BuiltInOnlineVoice>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val tagsJson = obj.optJSONArray("tags")
            val tags = buildList {
                if (tagsJson != null) {
                    for (j in 0 until tagsJson.length()) {
                        tagsJson.optString(j).takeIf(String::isNotBlank)?.let(::add)
                    }
                }
            }
            result += BuiltInOnlineVoice(
                id = obj.optString("id"),
                engine = obj.optString("engine"),
                code = obj.optString("code"),
                name = obj.optString("name").ifBlank { obj.optString("id") },
                gender = obj.optString("gender", "unknown"),
                age = obj.optString("age", "unknown"),
                locale = obj.optString("locale", "zh-CN"),
                tags = tags,
                sampleRate = obj.optInt("sampleRate", 0).takeIf { it > 0 },
            )
        }
        return result
    }
}

internal abstract class BuiltInOnlineCloudTtsProvider(
    override val type: CloudTtsProviderType,
    private val assetEngineKey: String,
) : CloudTtsProvider {
    private val client: () -> DirectOnlineSynthesis

    init {
        client = when (type) {
            CloudTtsProviderType.VolcTranslate -> { { VolcDirectOnlineSynthesis() } }
            CloudTtsProviderType.XfPeiyin -> { { XfDirectOnlineSynthesis() } }
            CloudTtsProviderType.EdgeFree -> { { EdgeDirectOnlineSynthesis() } }
            CloudTtsProviderType.BdoOnline -> { { BdoDirectOnlineSynthesis() } }
            else -> error("不是内置在线引擎：$type")
        }
    }

    override fun fetchVoices(engine: CloudTtsEngine): List<CloudTtsVoiceDescriptor> =
        BuiltInOnlineVoiceCatalog.forEngine(assetEngineKey).map { voice ->
            CloudTtsVoiceDescriptor(
                id = voice.id,
                displayName = voice.name.ifBlank { voice.id },
                locale = voice.locale,
                gender = voice.gender,
                styles = voice.tags,
                sampleRate = voice.sampleRate,
            )
        }

    override fun synthesize(
        engine: CloudTtsEngine,
        request: CloudTtsSynthesisRequest,
    ): CloudTtsAudio {
        val voice = BuiltInOnlineVoiceCatalog.find(assetEngineKey, request.voiceId)
        val providerType = type
        val providerCode = providerType.storageValue
        val resolvedCode = if (providerType == CloudTtsProviderType.BdoOnline) {
            (voice?.code ?: request.voiceId.removePrefix("bdotts_")).replace('_', ',')
        } else {
            voice?.code ?: request.voiceId
        }
        val onlineEngine = OnlineEngine(providerCode, engine.name).apply {
            code = providerCode
            url = engine.baseUrl
            header = engine.optionsJson
        }
        val options = runCatching { JSONObject(engine.optionsJson) }.getOrNull() ?: JSONObject()
        val speaker = OnlineSpeaker().apply {
            id = request.voiceId
            code = resolvedCode
            group = assetEngineKey
            param = when (providerType) {
                CloudTtsProviderType.BdoOnline -> resolvedCode
                CloudTtsProviderType.XfPeiyin ->
                    options.optString("vid").ifBlank { voice?.code ?: request.voiceId.removePrefix("xfpeiyin_") }
                CloudTtsProviderType.VolcTranslate ->
                    options.optString("speakerParam").ifBlank { resolvedCode }
                else -> options.optString("speakerParam")
            }
            name = voice?.name ?: request.voiceId
            locale = request.locale.ifBlank { voice?.locale ?: "zh-CN" }
            sampleRate = voice?.sampleRate ?: 24000
            extendUI = options.optString("extendUI")
        }
        val speedScale = (request.speed.coerceIn(0.25f, 4f) * 50f)
        val pitchScale = (request.pitch.coerceIn(0.25f, 4f) * 50f)
        val volumeScale = (request.volume.coerceIn(0.1f, 3f) * 50f)
        val synthesis = client()
        val pcm = synthesis.synthesize(
            engine = onlineEngine,
            speaker = speaker,
            speed = speedScale,
            pitch = pitchScale,
            volume = volumeScale,
            text = request.text,
        )
        require(pcm.isNotEmpty()) { "${providerType.profile.displayName} 没有产出音频" }
        val sampleRate = synthesis.lastSampleRate.takeIf { it > 0 } ?: 24000
        val wav = CloudAudioDecoder.pcm16MonoToWav(pcm, sampleRate)
        return CloudTtsAudio(wav, "wav", sampleRate)
    }
}

internal class VolcTranslateOnlineCloudTtsProvider :
    BuiltInOnlineCloudTtsProvider(CloudTtsProviderType.VolcTranslate, "huoshan")

internal class XfPeiyinOnlineCloudTtsProvider :
    BuiltInOnlineCloudTtsProvider(CloudTtsProviderType.XfPeiyin, "xfpeiyin")

internal class EdgeFreeOnlineCloudTtsProvider :
    BuiltInOnlineCloudTtsProvider(CloudTtsProviderType.EdgeFree, "edgetts")

internal class BdoOnlineCloudTtsProvider :
    BuiltInOnlineCloudTtsProvider(CloudTtsProviderType.BdoOnline, "bdotts")

internal interface DirectOnlineSynthesis {
    var lastSampleRate: Int
    fun synthesize(
        engine: OnlineEngine,
        speaker: OnlineSpeaker,
        speed: Float,
        pitch: Float,
        volume: Float,
        text: String,
    ): ByteArray
}

private abstract class SinkCollectingOnlineSynthesis : DirectOnlineSynthesis {
    override var lastSampleRate: Int = 0

    protected fun collect(block: (TtsStreamSink) -> Unit): ByteArray {
        val out = ByteArrayOutputStream(32_768)
        var error: String? = null
        block(object : TtsStreamSink {
            override fun onStart(sampleRate: Int) {
                lastSampleRate = sampleRate
            }

            override fun onPcmAvailable(pcm: ByteArray, offset: Int, length: Int) {
                if (length > 0) out.write(pcm, offset, length)
            }

            override fun onDone() = Unit

            override fun onError(message: String?) {
                error = message ?: "内置在线引擎合成失败"
            }

            override fun getTargetSampleRate(fallbackRate: Int): Int = fallbackRate
        })
        error?.let { throw IllegalStateException(it) }
        return out.toByteArray()
    }
}

private class VolcDirectOnlineSynthesis : SinkCollectingOnlineSynthesis() {
    override fun synthesize(
        engine: OnlineEngine,
        speaker: OnlineSpeaker,
        speed: Float,
        pitch: Float,
        volume: Float,
        text: String,
    ): ByteArray {
        val client = VolcTranslateTtsClient()
        return collect { sink ->
            client.synthesizeToSink(
                appCtx, speaker, speed, pitch, volume, text, sink,
            )
        }
    }
}

private class XfDirectOnlineSynthesis : SinkCollectingOnlineSynthesis() {
    override fun synthesize(
        engine: OnlineEngine,
        speaker: OnlineSpeaker,
        speed: Float,
        pitch: Float,
        volume: Float,
        text: String,
    ): ByteArray {
        val client = XfPeiyinTtsClient()
        return collect { sink ->
            client.synthesizeToSink(
                appCtx, speaker, speed, pitch, volume, text, sink,
            )
        }
    }
}

private class EdgeDirectOnlineSynthesis : SinkCollectingOnlineSynthesis() {
    override fun synthesize(
        engine: OnlineEngine,
        speaker: OnlineSpeaker,
        speed: Float,
        pitch: Float,
        volume: Float,
        text: String,
    ): ByteArray {
        val client = EdgeFreeTtsClient()
        return collect { sink ->
            client.synthesizeToSink(
                appCtx, speaker, speed, pitch, volume, text, sink,
            )
        }
    }
}

private class BdoDirectOnlineSynthesis : SinkCollectingOnlineSynthesis() {
    override fun synthesize(
        engine: OnlineEngine,
        speaker: OnlineSpeaker,
        speed: Float,
        pitch: Float,
        volume: Float,
        text: String,
    ): ByteArray {
        val client = BdoTtsClient()
        return collect { sink ->
            client.synthesizeToSink(
                appCtx, speaker, speed, pitch, volume, text, sink,
            )
        }
    }
}