package io.legado.app.data.repository.ai

import io.legado.app.domain.gateway.AiProfileGateway
import io.legado.app.domain.gateway.AiStreamEvent
import io.legado.app.domain.gateway.AiTextGateway
import io.legado.app.domain.model.AiAvailableModel
import io.legado.app.domain.model.AiGenerateRequest
import io.legado.app.domain.model.AiGenerateResponse
import io.legado.app.domain.model.AiModelConfig
import io.legado.app.domain.model.AiProviderConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * 文本 AI 的平台自动降级层。
 *
 * 单平台内部的多 Key 轮换与重试已经由各协议 Handler 的 KeyRotator/retryWithBackoff 完成；
 * 这里只负责「这个平台整条链路都失败了（额度耗尽、鉴权失败、网络不通、超时等）」时，
 * 按 [AiProfileGateway.getPlatformChainModels] 的顺序切到下一个启用的平台。
 *
 * 顺序约定：当前任务选用的模型先试一次，随后再按轮换列表顺序尝试其余已启用平台；
 * 当前模型本身也在列表里时不会重复尝试。流式请求在没有产生任何正文/工具调用前允许切换，
 * 一旦已经向下游输出正文或工具调用，就不再切换，避免半截内容与另一平台结果拼接。
 */
class PlatformFailoverAiTextGateway(
    private val delegate: AiTextGateway,
    private val chainModelsProvider: suspend () -> List<AiModelConfig>
) : AiTextGateway {

    constructor(delegate: AiTextGateway, aiProfileGateway: AiProfileGateway) : this(
        delegate,
        aiProfileGateway::getPlatformChainModels
    )

    override suspend fun generate(request: AiGenerateRequest): Result<AiGenerateResponse> {
        val candidates = fallbackCandidates(request.model)
        val primaryResult = delegate.generate(request)
        if (primaryResult.isSuccess) return primaryResult
        for (model in candidates) {
            currentCoroutineContext().ensureActive()
            val result = delegate.generate(request.copy(model = model))
            if (result.isSuccess) return result
        }
        // 保留主平台原始报错（例如 429 额度耗尽），避免被最后一个备用平台的错误覆盖误导排查
        return primaryResult
    }

    override fun generateStream(request: AiGenerateRequest): Flow<AiStreamEvent> = flow {
        val candidates = fallbackCandidates(request.model)
        var primaryError: Throwable? = null
        val attempts = listOf(request.model) + candidates
        for (model in attempts) {
            currentCoroutineContext().ensureActive()
            var emittedPayload = false
            try {
                delegate.generateStream(request.copy(model = model)).collect { event ->
                    when (event) {
                        is AiStreamEvent.Content,
                        is AiStreamEvent.ToolCallDelta,
                        is AiStreamEvent.Reasoning -> emittedPayload = true
                    }
                    emit(event)
                }
                return@flow
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (primaryError == null) primaryError = e
                // 思考/正文/工具调用已经交给下游，不能安全拼接另一个平台的结果
                if (emittedPayload) throw e
            }
        }
        throw primaryError ?: IllegalStateException("AI request failed on all platforms")
    }

    override suspend fun fetchModels(provider: AiProviderConfig): Result<List<AiAvailableModel>> =
        delegate.fetchModels(provider)

    override suspend fun testModel(model: AiModelConfig): Result<String> =
        delegate.testModel(model)

    private suspend fun fallbackCandidates(primary: AiModelConfig): List<AiModelConfig> {
        val chain = runCatching { chainModelsProvider() }.getOrDefault(emptyList())
        val seen = mutableSetOf(primary.id to primary.provider.id)
        return chain.filter { candidate ->
            seen.add(candidate.id to candidate.provider.id)
        }
    }
}
