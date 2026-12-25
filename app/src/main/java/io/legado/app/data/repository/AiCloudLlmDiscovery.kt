package io.legado.app.data.repository

import io.legado.app.data.entities.AiProviderProfile
import io.legado.app.domain.gateway.AiProfileGateway
import io.legado.app.domain.model.AiCapability
import io.legado.app.domain.model.AiModelDraft
import io.legado.app.domain.model.AiProviderDraft
import io.legado.app.domain.model.AiProtocol
import io.legado.app.domain.model.AiProviderPreset
import io.legado.app.domain.model.readaloud.CloudTtsEngine
import io.legado.app.domain.model.readaloud.CloudTtsProviderType
import io.legado.app.domain.model.readaloud.profile
import kotlinx.coroutines.flow.firstOrNull

/**
 * 从 MultiTTS AiConfigHelper.detectCloudLlmEngines 收敛来的自动发现：
 * 只读取用户已配置的云 TTS 引擎，把同一平台上可复用的 OpenAI 兼容聊天接口与多 Key
 * 导入阅读器 AI 配置，不访问网络、不覆盖已有 provider、不改默认任务模型。
 *
 * 只在 key 语义明确可复用时导入（OpenAI 官方/自定义兼容、阿里云、Gemini、智谱）；
 * 像 Fish Audio、BDo 这类纯语音平台不会被误当成 LLM 平台。
 */
object AiCloudLlmDiscovery {

    data class DiscoveredCloudLlm(
        val sourceEngineId: String,
        val sourceName: String,
        val label: String,
        val baseUrl: String,
        val apiKeys: List<String>,
        val protocol: String = AiProtocol.OPENAI_CHAT_COMPLETIONS,
        val suggestedModel: String,
        val suggestedModelName: String,
        val modelsUrl: String? = null,
    )

    fun discover(engine: CloudTtsEngine): DiscoveredCloudLlm? {
        if (!engine.enabled) return null
        val keys = engine.apiKey
            .split('\n', '\r', ',', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (keys.isEmpty()) return null
        val name = engine.name.ifBlank { engine.provider.profile.displayName }
        return when (engine.provider) {
            CloudTtsProviderType.AlibabaCloud -> DiscoveredCloudLlm(
                sourceEngineId = engine.id,
                sourceName = name,
                label = "$name (通义文本·${keys.size} Key)",
                baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
                apiKeys = keys,
                suggestedModel = "qwen-turbo",
                suggestedModelName = "通义千问 Turbo",
                modelsUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1/models",
            )
            CloudTtsProviderType.GeminiTts -> DiscoveredCloudLlm(
                sourceEngineId = engine.id,
                sourceName = name,
                label = "$name (Gemini·${keys.size} Key)",
                baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
                apiKeys = keys,
                suggestedModel = "gemini-2.5-flash",
                suggestedModelName = "Gemini Flash",
                modelsUrl = "https://generativelanguage.googleapis.com/v1beta/openai/models",
            )
            CloudTtsProviderType.Zhipu -> DiscoveredCloudLlm(
                sourceEngineId = engine.id,
                sourceName = name,
                label = "$name (智谱·${keys.size} Key)",
                baseUrl = "https://open.bigmodel.cn/api/paas/v4",
                apiKeys = keys,
                suggestedModel = "glm-4-flash",
                suggestedModelName = "GLM-4 Flash",
                modelsUrl = "https://open.bigmodel.cn/api/paas/v4/models",
            )
            CloudTtsProviderType.OpenAiSpeech,
            CloudTtsProviderType.OpenAiCompat -> {
                val base = normalizeOpenAiBase(engine)
                if (base.isBlank()) return null
                DiscoveredCloudLlm(
                    sourceEngineId = engine.id,
                    sourceName = name,
                    label = "$name (OpenAI兼容·${keys.size} Key)",
                    baseUrl = base,
                    apiKeys = keys,
                    suggestedModel = "gpt-4o-mini",
                    suggestedModelName = "GPT-4o mini",
                    modelsUrl = "$base/models",
                )
            }
            else -> null
        }
    }

    suspend fun importEngine(
        engine: CloudTtsEngine,
        gateway: AiProfileGateway,
    ): AiProviderProfile? {
        val discovered = discover(engine) ?: return null
        val existingProviders = gateway.observeProviders().firstOrNull().orEmpty()
        val existing = existingProviders.firstOrNull {
            it.protocol == discovered.protocol &&
                normalizeBase(it.baseUrl) == normalizeBase(discovered.baseUrl)
        }
        if (existing != null) return existing
        val provider = gateway.saveProvider(
            AiProviderDraft(
                providerName = discovered.label,
                protocol = discovered.protocol,
                baseUrl = discovered.baseUrl,
                modelsUrl = discovered.modelsUrl,
                apiKey = discovered.apiKeys.joinToString("\n"),
            )
        )
        gateway.saveModel(
            AiModelDraft(
                providerId = provider.id,
                modelName = discovered.suggestedModelName,
                modelId = discovered.suggestedModel,
                capabilities = setOf(AiCapability.STREAMING),
            )
        )
        return provider
    }

    private fun normalizeOpenAiBase(engine: CloudTtsEngine): String {
        val fallback = when (engine.provider) {
            CloudTtsProviderType.OpenAiSpeech -> "https://api.openai.com/v1"
            else -> ""
        }
        var url = engine.baseUrl.trim().ifBlank { fallback }.trimEnd('/')
        val suffixes = listOf("/audio/speech", "/tts", "/chat/completions", "/responses")
        for (suffix in suffixes) {
            if (url.endsWith(suffix)) {
                url = url.removeSuffix(suffix).trimEnd('/')
                break
            }
        }
        if (url.isBlank()) return ""
        if (!url.startsWith("http://") && !url.startsWith("https://")) return ""
        return url
    }

    private fun normalizeBase(url: String): String = url.trim().trimEnd('/').lowercase()
}