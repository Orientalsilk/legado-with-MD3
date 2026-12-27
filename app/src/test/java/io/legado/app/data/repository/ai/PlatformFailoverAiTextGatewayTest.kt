package io.legado.app.data.repository.ai

import io.legado.app.domain.gateway.AiStreamEvent
import io.legado.app.domain.gateway.AiTextGateway
import io.legado.app.domain.model.AiAvailableModel
import io.legado.app.domain.model.AiGenerateRequest
import io.legado.app.domain.model.AiGenerateResponse
import io.legado.app.domain.model.AiGenerationParams
import io.legado.app.domain.model.AiMessage
import io.legado.app.domain.model.AiMessageRole
import io.legado.app.domain.model.AiModelConfig
import io.legado.app.domain.model.AiProviderConfig
import io.legado.app.domain.model.AiProtocol
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformFailoverAiTextGatewayTest {
    private fun model(id: String) = AiModelConfig(
        id = id,
        provider = AiProviderConfig(id = "p-$id", name = id, protocol = AiProtocol.OPENAI_CHAT_COMPLETIONS, baseUrl = "https://$id.invalid", apiKey = "k"),
        displayName = id,
        modelId = id
    )

    private fun request(model: AiModelConfig) = AiGenerateRequest(
        model = model,
        messages = listOf(AiMessage(AiMessageRole.USER, "hi")),
        params = AiGenerationParams()
    )

    private class FakeGateway(
        private val onGenerate: suspend (AiGenerateRequest) -> Result<AiGenerateResponse>,
        private val onStream: (AiGenerateRequest) -> Flow<AiStreamEvent> = { flow { emit(AiStreamEvent.Content("ok")) } }
    ) : AiTextGateway {
        val attempted = mutableListOf<String>()
        var directTests = 0
        override suspend fun generate(request: AiGenerateRequest): Result<AiGenerateResponse> {
            attempted += request.model.id
            return onGenerate(request)
        }
        override fun generateStream(request: AiGenerateRequest): Flow<AiStreamEvent> =
            onStream(request).also { attempted += request.model.id }
        override suspend fun fetchModels(provider: AiProviderConfig): Result<List<AiAvailableModel>> =
            Result.success(emptyList())
        override suspend fun testModel(model: AiModelConfig): Result<String> {
            directTests++
            return Result.success("direct")
        }
    }

    @Test fun `generate falls back to next enabled platform on failure`() = runBlocking {
        val primary = model("primary")
        val second = model("second")
        val third = model("third")
        val fake = FakeGateway({ req ->
            if (req.model.id == third.id) Result.success(AiGenerateResponse("ok")) else Result.failure(IllegalStateException("fail ${req.model.id}"))
        })
        val gateway = PlatformFailoverAiTextGateway(fake) { listOf(primary, second, third) }

        val result = gateway.generate(request(primary))

        assertEquals("ok", result.getOrThrow().text)
        // primary is not tried twice even though it is also first in chain
        assertEquals(listOf("primary", "second", "third"), fake.attempted)
    }

    @Test fun `generate returns last failure when every platform fails`() = runBlocking {
        val primary = model("primary")
        val fallback = model("fallback")
        val fake = FakeGateway({ req -> Result.failure(IllegalStateException("fail ${req.model.id}")) })
        val gateway = PlatformFailoverAiTextGateway(fake) { listOf(fallback) }

        val result = gateway.generate(request(primary))

        assertTrue(result.isFailure)
        assertEquals(listOf("primary", "fallback"), fake.attempted)
    }

    @Test fun `stream switches platform when failure happens before any payload`() = runBlocking {
        val primary = model("primary")
        val fallback = model("fallback")
        val fake = FakeGateway(
            onGenerate = { Result.failure(IllegalStateException("unused")) },
            onStream = { req ->
                if (req.model.id == primary.id) {
                    flow { throw IllegalStateException("quota exhausted") }
                } else {
                    flow { emit(AiStreamEvent.Content("fallback text")) }
                }
            }
        )
        val gateway = PlatformFailoverAiTextGateway(fake) { listOf(fallback) }

        val events = gateway.generateStream(request(primary)).toList()

        assertEquals(listOf(AiStreamEvent.Content("fallback text")), events)
        assertEquals(listOf("primary", "fallback"), fake.attempted)
    }

    @Test fun `stream does not switch platform after content was emitted`() = runBlocking {
        val primary = model("primary")
        val fallback = model("fallback")
        val fake = FakeGateway(
            onGenerate = { Result.failure(IllegalStateException("unused")) },
            onStream = { req ->
                flow {
                    emit(AiStreamEvent.Content("partial"))
                    if (req.model.id == primary.id) throw IllegalStateException("broken mid-stream")
                }
            }
        )
        val gateway = PlatformFailoverAiTextGateway(fake) { listOf(fallback) }

        val received = mutableListOf<AiStreamEvent>()
        var failed = false
        try {
            gateway.generateStream(request(primary)).collect { received += it }
        } catch (_: IllegalStateException) {
            failed = true
        }

        assertTrue(failed)
        assertEquals(listOf(AiStreamEvent.Content("partial")), received)
        assertEquals(listOf("primary"), fake.attempted)
    }

    @Test fun `testModel bypasses platform fallback`() = runBlocking {
        val primary = model("primary")
        val fallback = model("fallback")
        val fake = FakeGateway({ Result.failure(IllegalStateException("should not fallback")) })
        val gateway = PlatformFailoverAiTextGateway(fake) { listOf(fallback) }

        assertEquals("direct", gateway.testModel(primary).getOrThrow())
        assertEquals(1, fake.directTests)
        assertTrue(fake.attempted.isEmpty())
    }

    @Test fun `generate keeps same model id when provider differs`() = runBlocking {
        val primary = model("shared-model")
        val otherProvider = AiModelConfig(
            id = "shared-model",
            provider = AiProviderConfig(
                id = "p-backup",
                name = "backup",
                protocol = AiProtocol.OPENAI_CHAT_COMPLETIONS,
                baseUrl = "https://backup.invalid",
                apiKey = "k"
            ),
            displayName = "shared-model",
            modelId = "shared-model"
        )
        val fake = FakeGateway({ req ->
            if (req.model.provider.id == "p-backup") {
                Result.success(AiGenerateResponse("from backup"))
            } else {
                Result.failure(IllegalStateException("primary down"))
            }
        })
        val gateway = PlatformFailoverAiTextGateway(fake) { listOf(primary, otherProvider) }

        val result = gateway.generate(request(primary))

        assertEquals("from backup", result.getOrThrow().text)
        assertEquals(listOf("shared-model", "shared-model"), fake.attempted)
    }

    @Test fun `generate preserves primary failure when all platforms fail`() = runBlocking {
        val primary = model("primary")
        val fallback = model("fallback")
        val fake = FakeGateway({ req ->
            Result.failure(IllegalStateException("err ${req.model.id}"))
        })
        val gateway = PlatformFailoverAiTextGateway(fake) { listOf(fallback) }

        val result = gateway.generate(request(primary))

        assertTrue(result.isFailure)
        assertEquals("err primary", result.exceptionOrNull()?.message)
    }

    @Test fun `stream does not switch platform after reasoning was emitted`() = runBlocking {
        val primary = model("primary")
        val fallback = model("fallback")
        val fake = FakeGateway(
            onGenerate = { Result.failure(IllegalStateException("unused")) },
            onStream = { req ->
                flow {
                    emit(AiStreamEvent.Reasoning("thinking"))
                    if (req.model.id == primary.id) throw IllegalStateException("broken after reasoning")
                }
            }
        )
        val gateway = PlatformFailoverAiTextGateway(fake) { listOf(fallback) }

        val received = mutableListOf<AiStreamEvent>()
        var failed = false
        try {
            gateway.generateStream(request(primary)).collect { received += it }
        } catch (_: IllegalStateException) {
            failed = true
        }

        assertTrue(failed)
        assertEquals(listOf(AiStreamEvent.Reasoning("thinking")), received)
        assertEquals(listOf("primary"), fake.attempted)
    }
}
