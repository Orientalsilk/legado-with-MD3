package io.legado.app.ui.book.readaloud

import io.legado.app.ui.book.readaloud.player.ReadAloudVoiceItemUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadAloudVoiceSheetLogicTest {

    private fun voice(
        id: String,
        name: String,
        platformKey: String = "",
        platformName: String = "",
        engineName: String = "MultiTTS",
        poolName: String = "",
        speakerId: String = "",
    ) = ReadAloudVoiceItemUi(
        id = id,
        name = name,
        engineType = "system",
        engineId = if (engineName == "MultiTTS") "org.nobody.multitts" else "engine-$id",
        engineName = engineName,
        speakerId = speakerId,
        platformKey = platformKey,
        platformName = platformName,
        poolName = poolName,
    )

    @Test
    fun `platform grouping merges same company engines and orders families`() {
        val voices = listOf(
            voice("1", "Algieba", "cloud_gemini", "Google Gemini"),
            voice("2", "晓晓", "microsoft_translate", "微软翻译"),
            voice("3", "云夏", "mstrans", "微软翻译"),
            voice("4", "小爱星河", "xiaomi", "小米语音"),
            voice("5", "云希", "edgetts", "Edge"),
            voice("6", "国学大师", "bdetts", "百度离线"),
            voice("7", "灵犀", "bdotts", "百度在线"),
        )
        val sections = buildVoiceSections(voices, VoiceGroupMode.Platform)
        assertEquals(
            listOf("百度", "小米", "微软", "Google"),
            sections.map { it.label },
        )
        val microsoft = sections.first { it.key == "family:microsoft" }
        assertEquals(3, microsoft.voices.size)
        assertEquals(
            listOf("国学大师", "灵犀"),
            sections.first { it.key == "family:baidu" }.voices.map { it.name },
        )
    }

    @Test
    fun `role grouping keeps unknown pool under other and sorts by pool order`() {
        val voices = listOf(
            voice("1", "B", poolName = "女性青年"),
            voice("2", "A", poolName = ""),
            voice("3", "C", poolName = "男性主角"),
            voice("4", "D", poolName = "女童"),
        )
        val sections = buildVoiceSections(voices, VoiceGroupMode.Role)
        assertEquals(listOf("男性主角", "女童", "女性青年", "其他"), sections.map { it.label })
        assertTrue(sections.last().key == "pool:其他")
    }

    @Test
    fun `search matches platform family pool and speaker id`() {
        val voices = listOf(
            voice("1", "国学大师", "bdetts", "百度离线", poolName = "男性青年", speakerId = "bdetts_guoxue24k"),
            voice("2", "晓晓", "mstrans_zh-CN-XiaoxiaoNeural_1", "微软翻译", poolName = "女性青年"),
            voice("3", "Algieba", "cloud_gemini_Algieba", "Google Gemini"),
        )
        assertEquals(listOf("1"), searchVoices(voices, "百度").map { it.id })
        assertEquals(listOf("2"), searchVoices(voices, "微软").map { it.id })
        assertEquals(listOf("1"), searchVoices(voices, "男性青年").map { it.id })
        assertEquals(listOf("1"), searchVoices(voices, "bdetts_guoxue").map { it.id })
        assertTrue(searchVoices(voices, "  ").isEmpty())
    }

    @Test
    fun `subtitle uses concrete engine and pool without repeating tokens in name`() {
        val plain = voice("1", "星河", "xiaomi", "小米语音", poolName = "女性青年")
        assertEquals("小米语音 · 女性青年", voiceSubtitle(plain))
        val prefixed = voice("2", "小米语音 · 星河", "xiaomi", "小米语音")
        assertNull(voiceSubtitle(prefixed))
    }
}
