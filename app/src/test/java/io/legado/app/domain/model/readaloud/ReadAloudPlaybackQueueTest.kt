package io.legado.app.domain.model.readaloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadAloudPlaybackQueueTest {

    private val queue = ReadAloudPlaybackQueue.from(
        listOf(
            item("旁白", 10, 0),
            item("“你好”", 12, 0, SpeechRoleType.Character),
            item("回答。", 30, 1),
        )
    )

    @Test
    fun `finds cue and offset by absolute chapter position`() {
        assertEquals(ReadAloudPlaybackCursor(0, 1), queue.cursorAt(11))
        assertEquals(ReadAloudPlaybackCursor(1, 2), queue.cursorAt(14))
    }

    @Test
    fun `moves gaps to next cue and clamps after chapter content`() {
        assertEquals(ReadAloudPlaybackCursor(2, 0), queue.cursorAt(20))
        assertEquals(ReadAloudPlaybackCursor(2, 3), queue.cursorAt(100))
    }

    @Test
    fun `navigates without paragraph assumptions`() {
        val middle = ReadAloudPlaybackCursor(1, 2)
        assertEquals(ReadAloudPlaybackCursor(0, 0), queue.previous(middle))
        assertEquals(ReadAloudPlaybackCursor(2, 0), queue.next(middle))
        assertNull(queue.previous(ReadAloudPlaybackCursor(0, 0)))
        assertNull(queue.next(ReadAloudPlaybackCursor(2, 0)))
    }

    @Test
    fun `chapter title is first playback cue but excluded from position lookup`() {
        val titledQueue = queue.withChapterTitle(" 第 1 章 ")

        assertEquals("第 1 章", titledQueue.cues.first().text)
        assertEquals(true, titledQueue.cues.first().isChapterTitle)
        assertEquals(1, titledQueue.leadingTitleCueCount)
        assertEquals(ReadAloudPlaybackCursor(1, 0), titledQueue.cursorAt(10))
        assertEquals(
            ReadAloudPlaybackCursor(1, 0),
            titledQueue.next(ReadAloudPlaybackCursor(0, 0)),
        )
    }

    @Test
    fun `empty playback queue does not become title-only queue`() {
        assertEquals(true, ReadAloudPlaybackQueue.Empty.withChapterTitle("标题").isEmpty)
    }

    /** 开多角色朗读时标题要跟旁白同一个人念（备用音色一起带上）；没给旁白音就还是引擎默认发音人。 */
    @Test
    fun `chapter title uses explicit narrator configuration including fallbacks`() {
        val narrator = ReadAloudVoice(
            id = "narrator",
            engineType = "http",
            engineId = "narrator",
            speakerId = "",
            displayName = "旁白",
        )
        val titled = ReadAloudPlaybackQueue
            .from(
                listOf(item("角色台词", 10, 0, role = SpeechRoleType.Character)),
                narration = SpeechVoiceSelection(narrator, listOf(narrator)),
            )
            .withChapterTitle("第 1 章")

        assertEquals(narrator, titled.cues.first().voice)
        assertEquals(listOf(narrator), titled.cues.first().fallbackVoices)
        assertNull(queue.withChapterTitle("第 1 章").cues.first().voice)
    }

    @Test
    fun `cue carries character name from speech segment for slave tts protocol`() {
        val named = ReadAloudPlaybackQueue.from(
            listOf(
                item(
                    "“你好”",
                    start = 0,
                    paragraph = 0,
                    role = SpeechRoleType.Character,
                    characterName = "林黛玉",
                ),
            ),
        )
        assertEquals("林黛玉", named.cues.single().characterName)
    }

    @Test
    fun `chapter title does not inherit a regex override on a narrator segment`() {
        val regexVoice = ReadAloudVoice("regex", "http", "engine", "", "正则角色")
        val titled = ReadAloudPlaybackQueue.from(
            listOf(
                item("正则命中", 0, 0, voice = regexVoice),
                item("正常旁白", 4, 0),
            ),
        ).withChapterTitle("第 1 章")

        assertNull(titled.cues.first().voice)
        assertEquals(regexVoice, titled.cues[1].voice)
    }

    @Test
    fun `withTransformedCues preserves narration seek and chapter title`() {
        val narrator = ReadAloudVoice("n", "system", "engine", "", "旁白")
        val merged = ReadAloudPlaybackQueue.from(
            listOf(item("甲乙", 0, 0), item("丙丁", 2, 0)),
            narration = SpeechVoiceSelection(voice = narrator),
        ).withTransformedCues { cues ->
            listOf(cues[0].copy(text = cues[0].text + cues[1].text, chapterEnd = cues[1].chapterEnd))
        }.withChapterTitle("第 1 章")

        assertEquals(2, merged.cues.size)
        assertEquals(narrator, merged.cues.first().voice)
        assertEquals("甲乙丙丁", merged.cues[1].text)
        assertEquals(ReadAloudPlaybackCursor(1, 3), merged.cursorAt(3))
    }

    /** 等长改写不能被当成「没变」吞掉：并句只是特例，按未变就直接返回原始队列会静默丢改动。 */
    @Test
    fun `withTransformedCues applies a same size rewrite`() {
        val rewritten = queue.withTransformedCues { cues ->
            cues.map { it.copy(characterName = "改写后") }
        }

        assertEquals("改写后", rewritten.cues.first().characterName)
        // 内容原样返回时仍短路回原队列
        val same = queue.withTransformedCues { it.toList() }
        assertEquals(queue.cues, same.cues)
    }

    private fun item(
        text: String,
        start: Int,
        paragraph: Int,
        role: SpeechRoleType = SpeechRoleType.Narrator,
        voice: ReadAloudVoice? = null,
        fallback: List<ReadAloudVoice> = emptyList(),
        characterName: String = "",
    ): SpeechPlanItem = SpeechPlanItem(
        segment = ChapterSpeechSegment(
            id = "$start",
            analysisId = "analysis",
            bookUrl = "book",
            chapterIndex = 1,
            paragraphIndex = paragraph,
            start = 0,
            end = text.length,
            chapterPosition = start,
            text = text,
            roleType = role,
            characterName = characterName,
            source = SpeechResolutionSource.Rule,
        ),
        voice = voice,
        fallbackVoices = fallback,
    )
}
