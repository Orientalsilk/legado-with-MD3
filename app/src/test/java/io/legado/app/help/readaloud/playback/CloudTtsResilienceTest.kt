package io.legado.app.help.readaloud.playback

import io.legado.app.domain.model.readaloud.CloudTtsAudio
import io.legado.app.domain.model.readaloud.CloudTtsEngine
import io.legado.app.domain.model.readaloud.CloudTtsProviderType
import io.legado.app.domain.model.readaloud.CloudTtsSynthesisRequest
import io.legado.app.domain.model.readaloud.CloudTtsVoiceDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class CloudTtsResilienceTest {

    @Test
    fun `multi line keys are parsed and paired with multi line secrets`() {
        val engine = engine(apiKey = "k1\n k2 , k3 \n", secretKey = "s1\ns2")
        val credentials = CloudTtsKeyPool.credentials(engine)
        assertEquals(listOf("k1", "k2", "k3"), credentials.map { it.apiKey })
        assertEquals(listOf("s1", "s2", "s1"), credentials.map { it.secretKey })
    }

    @Test
    fun `missing api key still yields one blank credential for builtin online engines`() {
        val credentials = CloudTtsKeyPool.credentials(engine(apiKey = "", secretKey = ""))
        assertEquals(1, credentials.size)
        assertEquals("", credentials[0].apiKey)
    }

    @Test
    fun `transport options are clamped and have safe defaults`() {
        val parsed = CloudTtsTransportOptions.parse(
            """{"maxConcurrency":99,"maxAttempts":0,"retryBackoffMs":99999}"""
        )
        assertEquals(16, parsed.maxConcurrency)
        assertEquals(1, parsed.maxAttempts)
        assertEquals(5000L, parsed.retryBackoffMs)
        assertEquals(CloudTtsTransportOptions(), CloudTtsTransportOptions.parse("not json"))
    }

    @Test
    fun `retryable classification rotates auth and rate limit but not bad request`() {
        assertTrue(ResilientCloudTtsProvider.isRetryable(IOException("HTTP 429: too many requests")))
        assertTrue(ResilientCloudTtsProvider.isRetryable(IOException("HTTP 503: unavailable")))
        assertTrue(ResilientCloudTtsProvider.shouldTryNextKey(IOException("HTTP 401: invalid api key")))
        assertFalse(ResilientCloudTtsProvider.shouldTryNextKey(IOException("HTTP 400: bad voice")))
        assertFalse(ResilientCloudTtsProvider.isRetryable(IOException("Cancelled")))
    }

    @Test
    fun `provider rotates to next key after retryable failure and keeps working key next`() {
        val seenKeys = ArrayList<String>()
        var calls = 0
        val delegate = object : CloudTtsProvider {
            override val type = CloudTtsProviderType.OpenAiSpeech
            override fun fetchVoices(engine: CloudTtsEngine) = emptyList<CloudTtsVoiceDescriptor>()
            override fun synthesize(
                engine: CloudTtsEngine,
                request: CloudTtsSynthesisRequest,
            ): CloudTtsAudio {
                seenKeys += engine.apiKey
                calls++
                if (calls == 1) throw IOException("HTTP 429: quota")
                return CloudTtsAudio(byteArrayOf(1, 2, 3), "mp3")
            }
        }
        val provider = ResilientCloudTtsProvider(delegate, CloudTtsConcurrencyLimiter())
        val engine = engine(apiKey = "bad-key\ngood-key", optionsJson = """{"maxAttempts":1,"retryBackoffMs":0}""")
        val result = provider.synthesize(engine, CloudTtsSynthesisRequest("你好", "alloy"))
        assertEquals(3, result.bytes.size)
        assertEquals(listOf("bad-key", "good-key"), seenKeys)

        // 成功 Key 被提升为起点，下一次直接使用，不再先撞坏 Key。
        calls = 1
        provider.synthesize(engine, CloudTtsSynthesisRequest("再来一句", "alloy"))
        assertEquals(listOf("bad-key", "good-key", "good-key"), seenKeys)
    }

    private fun engine(
        apiKey: String,
        secretKey: String = "",
        optionsJson: String = "{}",
    ) = CloudTtsEngine(
        id = "test-${System.nanoTime()}",
        name = "测试引擎",
        provider = CloudTtsProviderType.OpenAiSpeech,
        apiKey = apiKey,
        secretKey = secretKey,
        optionsJson = optionsJson,
    )
}