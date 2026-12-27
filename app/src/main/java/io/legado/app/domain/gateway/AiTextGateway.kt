package io.legado.app.domain.gateway

import io.legado.app.domain.model.AiGenerateRequest
import io.legado.app.domain.model.AiGenerationParams
import io.legado.app.domain.model.AiMessage
import io.legado.app.domain.model.AiMessageRole
import io.legado.app.domain.model.AiModelConfig
import io.legado.app.domain.model.AiGenerateResponse
import io.legado.app.domain.model.AiAvailableModel
import io.legado.app.domain.model.AiProviderConfig
import kotlinx.coroutines.flow.Flow

sealed interface AiStreamEvent {
    data class Content(val text: String) : AiStreamEvent
    data class Reasoning(val text: String) : AiStreamEvent
    data class ToolCallDelta(
        val id: String?,
        val index: Int?,
        val name: String?,
        val argumentsDelta: String?,
        val rawType: String
    ) : AiStreamEvent
}

interface AiTextGateway {
    suspend fun generate(request: AiGenerateRequest): Result<AiGenerateResponse>
    fun generateStream(request: AiGenerateRequest): Flow<AiStreamEvent>
    suspend fun fetchModels(provider: AiProviderConfig): Result<List<AiAvailableModel>>
    /**
     * 只测试这一个平台/模型，不做跨平台降级；默认实现走一次最小生成请求。
     * 平台轮换页的单条测试与批量测试必须走这里，避免把别的平台的成功算到当前条目上。
     */
    suspend fun testModel(model: AiModelConfig): Result<String> =
        generate(
            AiGenerateRequest(
                model = model,
                messages = listOf(
                    AiMessage(AiMessageRole.SYSTEM, "Reply with OK only."),
                    AiMessage(AiMessageRole.USER, "Connection test")
                ),
                params = AiGenerationParams(temperature = 0f, maxOutputTokens = 16),
                timeoutMillis = 15_000L
            )
        ).mapCatching { response -> response.text.trim().ifEmpty { error("AI returned empty text") } }
}
