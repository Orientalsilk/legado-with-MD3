package io.legado.app.data.repository

import io.legado.app.domain.model.readaloud.CloudTtsEngine
import io.legado.app.domain.model.readaloud.CloudTtsProviderType
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * MultiTTS `multitts-md3-full-backup-v1` 全量备份的纯解析器：
 * 把云引擎 param、音色和声音池 YAML 映射成阅读器模型，不依赖 Android/Room，方便单测。
 */
object MultiTtsBackupParser {

    const val BACKUP_FORMAT = "multitts-md3-full-backup-v1"

    data class ImportedSpeaker(
        val engineCode: String,
        val speakerId: String,
        val displayName: String,
        val locale: String = "",
        val gender: String = "",
        val group: String = "",
    )

    data class ImportedPoolMember(
        val name: String,
        val value: String,
        val active: Boolean = true,
    )

    data class ImportedPool(
        val group: String,
        val name: String,
        val members: List<ImportedPoolMember>,
    )

    fun parseBackup(rawJson: String): Pair<List<CloudTtsEngine>, List<ImportedSpeaker>> {
        val root = JSONObject(rawJson)
        if (root.optString("format") != BACKUP_FORMAT) {
            error("不是 MultiTTS 全量备份：format=${root.optString("format").ifBlank { "空" }}")
        }
        val engines = parseCloudEngines(root.optJSONArray("cloudEngines"))
        val speakers = parseSpeakers(root.optJSONArray("cloudSpeakers"))
        return engines to speakers
    }

    fun parseCloudEngines(arr: JSONArray?): List<CloudTtsEngine> {
        if (arr == null) return emptyList()
        val out = ArrayList<CloudTtsEngine>(arr.length())
        val now = System.currentTimeMillis()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val mapped = mapCloudEngine(obj, now) ?: continue
            out += mapped
        }
        return out
    }

    private fun mapCloudEngine(obj: JSONObject, now: Long): CloudTtsEngine? {
        val rawCode = obj.optString("code").trim()
        val name = obj.optString("name").trim().ifBlank { rawCode }.ifBlank { "MultiTTS 云端引擎" }
        val type = obj.optString("type").trim()
        val param = runCatching { JSONObject(obj.optString("param").ifBlank { "{}" }) }.getOrNull()
        val paramProvider = param?.optString("providerType").orEmpty()
        val rawUrl = obj.optString("url").trim().substringBefore(",={").trim()
        val provider = mapProvider(paramProvider, type, rawUrl, name) ?: return null
        val apiKey = param?.optString("apiKey").orEmpty()
        val secretKey = param?.optString("secretKey").orEmpty()
        val baseUrl = param?.optString("baseUrl").orEmpty().ifBlank { rawUrl }
        val model = param?.optString("model").orEmpty()
        val options = JSONObject().apply {
            val extra = param ?: JSONObject()
            listOf("style", "instructions", "referenceAudioBase64", "referenceAudioName", "maxConcurrency", "timeoutSeconds")
                .forEach { key ->
                    if (extra.has(key)) put(key, extra.opt(key))
                }
            if (rawCode.isNotBlank()) put("multiTtsCode", rawCode)
        }
        val id = "multitts-${rawCode.ifBlank { UUID.nameUUIDFromBytes("$provider|$name|$baseUrl".toByteArray()) }}"
        return CloudTtsEngine(
            id = id,
            name = name,
            provider = provider,
            baseUrl = baseUrl.trim(),
            apiKey = apiKey,
            secretKey = secretKey,
            region = param?.optString("region").orEmpty(),
            appId = param?.optString("appId").orEmpty(),
            model = model,
            optionsJson = options.toString(),
            enabled = true,
            createdAt = now,
            updatedAt = now,
        )
    }

    private fun mapProvider(
        paramProvider: String,
        engineType: String,
        url: String,
        name: String,
    ): CloudTtsProviderType? {
        val raw = paramProvider.ifBlank { engineType }.lowercase()
        val direct = when (raw) {
            "cloud_openai", "openai" -> CloudTtsProviderType.OpenAiSpeech
            "cloud_openai_compat", "openai_compat", "openai-compat" -> CloudTtsProviderType.OpenAiCompat
            "cloud_gemini", "gemini" -> CloudTtsProviderType.GeminiTts
            "cloud_mimo", "mimo" -> CloudTtsProviderType.Mimo
            "cloud_fishaudio", "fishaudio", "fish_audio", "fish" -> CloudTtsProviderType.FishAudio
            "cloud_azure", "azure" -> CloudTtsProviderType.AzureSpeech
            "cloud_dashscope", "dashscope", "alibaba", "alibaba_cloud" -> CloudTtsProviderType.AlibabaCloud
            "cloud_polly", "polly", "aws_polly" -> CloudTtsProviderType.AwsPolly
            "cloud_volcengine", "volcengine", "volcano" -> CloudTtsProviderType.Volcengine
            "cloud_zhipu", "zhipu" -> CloudTtsProviderType.Zhipu
            else -> null
        }
        if (direct != null) return direct
        val combined = "$url $name".lowercase()
        return when {
            combined.contains("fish.audio") || combined.contains("fish audio") -> CloudTtsProviderType.FishAudio
            combined.contains("xiaomimimo") || combined.contains("mimo") -> CloudTtsProviderType.Mimo
            combined.contains("generativelanguage") || combined.contains("gemini") -> CloudTtsProviderType.GeminiTts
            combined.contains("speech.microsoft.com") || combined.contains("azure") -> CloudTtsProviderType.AzureSpeech
            combined.contains("dashscope") || combined.contains("aliyuncs") -> CloudTtsProviderType.AlibabaCloud
            combined.contains("polly") || combined.contains("amazonaws") -> CloudTtsProviderType.AwsPolly
            combined.contains("openspeech.bytedance") || combined.contains("volcengine") -> CloudTtsProviderType.Volcengine
            combined.contains("bigmodel.cn") || combined.contains("zhipu") || combined.contains("glm-tts") -> CloudTtsProviderType.Zhipu
            combined.contains("api.openai.com") -> CloudTtsProviderType.OpenAiSpeech
            url.startsWith("http") -> CloudTtsProviderType.OpenAiCompat
            else -> null
        }
    }

    fun parseSpeakers(arr: JSONArray?): List<ImportedSpeaker> {
        if (arr == null) return emptyList()
        val out = ArrayList<ImportedSpeaker>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val code = obj.optString("code").trim()
            val param = obj.optString("param").trim()
            // MultiTTS 合成时优先用 speaker.param 作为 provider voice，其次才是短代号 code。
            val speakerId = param.ifBlank { code }.ifBlank { id }
            if (speakerId.isBlank()) continue
            out += ImportedSpeaker(
                engineCode = obj.optString("group").trim(),
                speakerId = speakerId,
                displayName = obj.optString("name").trim().ifBlank { speakerId },
                locale = obj.optString("locale").trim(),
                gender = obj.optString("gender").trim(),
                group = obj.optString("group").trim(),
            )
        }
        return out
    }

    fun parseVoicePoolYaml(yaml: String): List<ImportedPool> {
        if (yaml.isBlank()) return emptyList()
        val pools = ArrayList<ImportedPool>()
        var currentGroup = ""
        val members = ArrayList<ImportedPoolMember>()
        var currentName = ""
        var currentValue = ""
        var currentActive = true
        fun flushMember() {
            if (currentValue.isNotBlank()) {
                members += ImportedPoolMember(currentName, currentValue, currentActive)
            }
            currentName = ""
            currentValue = ""
            currentActive = true
        }
        fun flushPool() {
            flushMember()
            if (currentGroup.isNotBlank() && members.isNotEmpty()) {
                pools += ImportedPool(currentGroup, currentGroup, members.toList())
            }
            members.clear()
        }
        for (rawLine in yaml.lineSequence()) {
            val line = rawLine.trimEnd()
            if (line.isBlank()) continue
            if (!line.startsWith(" ") && line.endsWith(":")) {
                flushPool()
                currentGroup = unquoteYaml(line.dropLast(1).trim())
                continue
            }
            val trimmed = line.trim()
            if (trimmed.startsWith("- ")) {
                flushMember()
                val rest = trimmed.substring(2).trim()
                val fields: List<Pair<String, String>> = if (rest.startsWith("{") && rest.endsWith("}")) {
                    rest.substring(1, rest.length - 1)
                        .split(",")
                        .mapNotNull { parseInlineKv(it.trim()) }
                } else {
                    listOfNotNull(parseInlineKv(rest))
                }
                fields.forEach { (k, v) ->
                    when (k.trim()) {
                        "activate" -> currentActive = v.equals("true", ignoreCase = true)
                        "name" -> currentName = v
                        "value" -> currentValue = v
                        "group" -> { /* 成员所在分组，外层 key 已记录 */ }
                    }
                }
            } else {
                parseInlineKv(trimmed)?.let { (k, v) ->
                    when (k) {
                        "activate" -> currentActive = v.equals("true", ignoreCase = true)
                        "name" -> currentName = v
                        "value" -> currentValue = v
                    }
                }
            }
        }
        flushPool()
        return pools
    }

    private fun parseInlineKv(text: String): Pair<String, String>? {
        val idx = text.indexOf(':')
        if (idx <= 0) return null
        val key = text.substring(0, idx).trim()
        val value = unquoteYaml(text.substring(idx + 1).trim())
        return key to value
    }

    private fun unquoteYaml(value: String): String {
        if (value.length >= 2) {
            if ((value.startsWith("\"") && value.endsWith("\"")) ||
                (value.startsWith("'") && value.endsWith("'"))
            ) return value.substring(1, value.length - 1)
        }
        return value
    }

}
