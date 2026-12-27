package io.legado.app.domain.model

import io.legado.app.data.repository.ai.KeyRotator
import org.junit.Assert.assertEquals
import org.junit.Test

class AiApiKeysTest {
    @Test
    fun `parses keys separated by newlines spaces commas and chinese commas`() {
        val raw = "AIza1\nAIza2 AIza3,AIza4，AIza5;AIza6\r\nAIza1"
        assertEquals(listOf("AIza1", "AIza2", "AIza3", "AIza4", "AIza5", "AIza6"), AiApiKeys.parse(raw))
        assertEquals("AIza1\nAIza2\nAIza3\nAIza4\nAIza5\nAIza6", AiApiKeys.normalize(raw))
    }

    @Test
    fun `key rotator treats whitespace separated keys as separate keys`() {
        val rotator = KeyRotator("key1 key2\tkey3\nkey4")
        assertEquals(4, rotator.keyCount)
        val seen = buildSet {
            add(rotator.currentKey)
            repeat(3) { add(rotator.rotate()) }
        }
        assertEquals(setOf("key1", "key2", "key3", "key4"), seen)
    }
}
