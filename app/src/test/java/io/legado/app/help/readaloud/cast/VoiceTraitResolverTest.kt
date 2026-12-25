package io.legado.app.help.readaloud.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTraitResolverTest {

    @Test
    fun `gender and age come from generic name signals`() {
        val child = VoiceTraitResolver.resolve("温柔女童音")
        assertEquals("female", child.gender)
        assertEquals(VoiceTraitResolver.AGE_CHILD, child.ageBand)
        assertTrue(child.hasGender && child.hasAge)

        val elder = VoiceTraitResolver.resolve("沉稳大爷")
        assertEquals("male", elder.gender)
        assertEquals(VoiceTraitResolver.AGE_ELDERLY, elder.ageBand)
    }

    @Test
    fun `ambiguous mixed gender text stays unknown instead of guessing`() {
        val traits = VoiceTraitResolver.resolve("男女通用")
        assertEquals("", traits.gender)
        assertFalse(traits.hasGender)
    }

    @Test
    fun `catalog metadata wins only where text is silent`() {
        val resolved = VoiceTraitResolver.resolve(
            name = "晓晓",
            id = "zh-CN-XiaoxiaoNeural",
            catalog = { "female|young_adult" },
        )
        assertEquals("female", resolved.gender)
        assertEquals(VoiceTraitResolver.AGE_YOUNG, resolved.ageBand)
        assertEquals("catalog", resolved.source)

        val textWins = VoiceTraitResolver.resolve(
            name = "男童",
            id = "x",
            catalog = { "female|elderly" },
        )
        assertEquals("male", textWins.gender)
        assertEquals(VoiceTraitResolver.AGE_CHILD, textWins.ageBand)
    }

    @Test
    fun `db gender is last resort`() {
        val traits = VoiceTraitResolver.resolve(name = "晓晓", dbGender = "female")
        assertEquals("female", traits.gender)
        assertEquals("db", traits.source)
    }

    @Test
    fun `distance guard blocks two bands apart but allows adjacent`() {
        assertTrue(VoiceTraitResolver.tooFar(VoiceTraitResolver.AGE_CHILD, VoiceTraitResolver.AGE_ADULT))
        assertFalse(VoiceTraitResolver.tooFar(VoiceTraitResolver.AGE_TEEN, VoiceTraitResolver.AGE_YOUNG))
        assertFalse(VoiceTraitResolver.tooFar(VoiceTraitResolver.AGE_UNKNOWN, VoiceTraitResolver.AGE_ELDERLY))
    }
}