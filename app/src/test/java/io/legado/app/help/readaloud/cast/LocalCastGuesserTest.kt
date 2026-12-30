package io.legado.app.help.readaloud.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalCastGuesserTest {
    private val pools = listOf("男青年", "男中年", "男老年", "女青年", "女中年", "女老年")

    @Test
    fun attributionAfterQuote() {
        val text = "“⟦0⟧你来了。”张三说。\n“⟦1⟧嗯。”李老太太道。"
        val r = LocalCastGuesser.guess(text, listOf(0, 1), emptyList(), pools)
        assertEquals("张三", r.first { it.ordinal == 0 }.name)
        assertEquals("男青年", r.first { it.ordinal == 0 }.pool)
        assertEquals("女老年", r.first { it.ordinal == 1 }.pool)
    }

    @Test
    fun unknownSpeakerLeftEmpty() {
        val text = "“⟦0⟧你来了。”\n“⟦1⟧嗯。”"
        assertNull(LocalCastGuesser.guess(text, listOf(0, 1), emptyList(), pools).firstOrNull())
    }

    @Test
    fun knownCharacterReused() {
        val text = "“⟦0⟧走吧。”小花低声道。"
        val known = listOf(LocalCastGuesser.Known("李小花", "女青年", listOf("小花")))
        val r = LocalCastGuesser.guess(text, listOf(0), known, pools)
        assertEquals("李小花", r.single().name)
    }

    @Test
    fun adverbialSpeechTagsNeverBecomeCharacterNames() {
        // 线下实测过的假角色来源：把发声/神态修饰语当成主语（扬声 / 倏地正色），必须留空
        val text = listOf(
            "“⟦0⟧站住！”扬声喝道。",
            "“⟦1⟧放肆！”倏地正色道。",
            "“⟦2⟧退下！”他倏地正色道。",
        ).joinToString("\n")
        val r = LocalCastGuesser.guess(text, listOf(0, 1, 2), emptyList(), pools)
        assertTrue(r.toString(), r.isEmpty())
    }

    @Test
    fun descriptiveStateWordIsStrippedToKeepRealName() {
        // 以前「诸葛亮羞惭道」会被截尾拼成「明羞惭」；现在剥掉神态词后应还原成诸葛亮
        val text = "“⟦0⟧在下知错。”诸葛亮羞惭道。"
        val r = LocalCastGuesser.guess(text, listOf(0), emptyList(), pools)
        assertEquals("诸葛亮", r.single().name)
        assertEquals("男青年", r.single().pool)
    }

    @Test
    fun surnameTitleAndNicknameShapesAreStillAccepted() {
        val text = listOf(
            "“⟦0⟧来了。”老张笑道。",
            "“⟦1⟧嗯。”掌柜点头道。",
            "“⟦2⟧嗯。”王大锤道。",
        ).joinToString("\n")
        val r = LocalCastGuesser.guess(text, listOf(0, 1, 2), emptyList(), pools)
        assertEquals(listOf("老张", "掌柜", "王大锤"), r.sortedBy { it.ordinal }.map { it.name })
    }

    @Test
    fun pronounWithVoiceAdverbContinuesPreviousSpeaker() {
        // 「他扬声喝道」仍应稳定切出代词「他」，承接上一句点名的男声
        val text = "“⟦0⟧你来了。”张三说。\n“⟦1⟧站住！”他扬声喝道。"
        val r = LocalCastGuesser.guess(text, listOf(0, 1), emptyList(), pools)
        assertEquals("张三", r.first { it.ordinal == 1 }.name)
    }
}
