package io.legado.app.help.readaloud.playback

import android.app.Application
import io.legado.app.domain.model.readaloud.CharacterPerformanceProfile
import io.legado.app.domain.model.readaloud.ReadAloudPlaybackCue
import io.legado.app.domain.model.readaloud.SpeechRoleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class MultiTtsSlaveProtocolTest {

    @Test
    fun `params carry role emotion and zero pause so legado owns rhythm`() {
        val cue = cue(
            roleType = SpeechRoleType.Character,
            characterId = "c-lin",
            characterName = "林黛玉",
            emotion = "cheerful",
            performance = CharacterPerformanceProfile(
                characterId = "c-lin",
                role = "女主角",
                personality = "敏感细腻，言辞伶俐",
            ),
        )

        val params = MultiTtsSlaveProtocol.params(cue)

        assertEquals("1", params.getString(MultiTtsSlaveProtocol.KEY_SLAVE))
        assertEquals("林黛玉", params.getString(MultiTtsSlaveProtocol.KEY_ROLE_NAME))
        assertEquals("character", params.getString(MultiTtsSlaveProtocol.KEY_ROLE_TYPE))
        assertEquals("cheerful", params.getString(MultiTtsSlaveProtocol.KEY_EMOTION))
        assertEquals(0, params.getInt(MultiTtsSlaveProtocol.KEY_PAUSE_AFTER_MS, -1))
        val instruction = params.getString(MultiTtsSlaveProtocol.KEY_INSTRUCTION)
        assertNotNull(instruction)
        assertTrue(instruction!!.contains("女主角"))
        assertTrue(instruction.contains("敏感细腻"))
        assertEquals("cheerful", params.getString(MultiTtsSlaveProtocol.KEY_STYLE))
    }

    @Test
    fun `params carry current book name so follower can replace stale notification book`() {
        val cue = cue(roleType = SpeechRoleType.Narrator, characterId = null)
        val params = MultiTtsSlaveProtocol.params(cue, bookName = "  贞观大闲人  ")
        assertEquals("贞观大闲人", params.getString(MultiTtsSlaveProtocol.KEY_BOOK_NAME))

        val blank = MultiTtsSlaveProtocol.params(cue, bookName = "   ")
        assertFalse(blank.containsKey(MultiTtsSlaveProtocol.KEY_BOOK_NAME))

        val missing = MultiTtsSlaveProtocol.params(cue)
        assertFalse(missing.containsKey(MultiTtsSlaveProtocol.KEY_BOOK_NAME))

        val flattened = MultiTtsSlaveProtocol.params(
            cue,
            bookName = "  《贞观\r\n大闲人》\t第二部  ",
        )
        assertEquals(
            "《贞观 大闲人》 第二部",
            flattened.getString(MultiTtsSlaveProtocol.KEY_BOOK_NAME),
        )

        val truncated = MultiTtsSlaveProtocol.params(cue, bookName = "书".repeat(200))
        val book = truncated.getString(MultiTtsSlaveProtocol.KEY_BOOK_NAME)
        assertNotNull(book)
        assertEquals(120, book!!.length)
    }

    @Test
    fun `unknown role with character id is treated as dialogue not narration`() {
        val withCharacter = cue(
            roleType = SpeechRoleType.Unknown,
            characterId = "c-1",
            characterName = "宝玉",
        )
        assertEquals(
            "character",
            MultiTtsSlaveProtocol.params(withCharacter).getString(MultiTtsSlaveProtocol.KEY_ROLE_TYPE),
        )

        val plainUnknown = cue(
            roleType = SpeechRoleType.Unknown,
            characterId = null,
            characterName = "",
        )
        assertEquals(
            "unknown",
            MultiTtsSlaveProtocol.params(plainUnknown).getString(MultiTtsSlaveProtocol.KEY_ROLE_TYPE),
        )
    }

    @Test
    fun `narrator and null cue still send narrator marker`() {
        val narrator = cue(roleType = SpeechRoleType.Narrator, characterId = null, characterName = "")
        assertEquals(
            "narrator",
            MultiTtsSlaveProtocol.params(narrator).getString(MultiTtsSlaveProtocol.KEY_ROLE_TYPE),
        )

        val params = MultiTtsSlaveProtocol.params(null)
        assertEquals("1", params.getString(MultiTtsSlaveProtocol.KEY_SLAVE))
        assertEquals("narrator", params.getString(MultiTtsSlaveProtocol.KEY_ROLE_TYPE))
        assertEquals("", params.getString(MultiTtsSlaveProtocol.KEY_ROLE_NAME))
        assertEquals(0, params.getInt(MultiTtsSlaveProtocol.KEY_PAUSE_AFTER_MS, -1))
        assertNull(params.getString(MultiTtsSlaveProtocol.KEY_INSTRUCTION))
        assertFalse(params.containsKey(MultiTtsSlaveProtocol.KEY_STYLE))
    }

    @Test
    fun `thought keeps thought role type`() {
        val thought = cue(
            roleType = SpeechRoleType.Thought,
            characterId = "c-1",
            characterName = "宝玉",
        )
        assertEquals(
            "thought",
            MultiTtsSlaveProtocol.params(thought).getString(MultiTtsSlaveProtocol.KEY_ROLE_TYPE),
        )
    }

    @Test
    fun `explicit style override wins and neutral emotion omits style`() {
        val neutral = cue(
            roleType = SpeechRoleType.Narrator,
            characterId = null,
            characterName = "",
            emotion = "neutral",
        )
        assertFalse(
            MultiTtsSlaveProtocol.params(neutral).containsKey(MultiTtsSlaveProtocol.KEY_STYLE)
        )

        val overridden = MultiTtsSlaveProtocol.params(
            cue(
                roleType = SpeechRoleType.Character,
                characterId = "c-1",
                characterName = "宝玉",
                emotion = "sad",
            ),
            styleOverride = "gentle",
        )
        assertEquals("gentle", overridden.getString(MultiTtsSlaveProtocol.KEY_STYLE))
    }

    @Test
    fun `mergeSameRoleCues combines consecutive matching cues up to maxChars`() {
        val c1 = cue(SpeechRoleType.Narrator, null, emotion = "calm").copy(text = "第一句。", chapterStart = 0, chapterEnd = 4)
        val c2 = cue(SpeechRoleType.Narrator, null, emotion = "CALM").copy(text = "第二句。", chapterStart = 4, chapterEnd = 8)
        val c3 = cue(SpeechRoleType.Character, "c-lin", "林黛玉", emotion = "sad").copy(text = "第三句。", chapterStart = 8, chapterEnd = 12)
        val c4 = cue(SpeechRoleType.Character, "c-lin", "林黛玉", emotion = "sad").copy(text = "第四句。", chapterStart = 13, chapterEnd = 17)

        val merged = MultiTtsSlaveProtocol.mergeSameRoleCues(listOf(c1, c2, c3, c4), maxChars = 100)
        assertEquals(2, merged.size)
        assertEquals("第一句。第二句。", merged[0].text)
        assertEquals(0, merged[0].chapterStart)
        assertEquals(8, merged[0].chapterEnd)
        assertEquals("第三句。\n第四句。", merged[1].text)
        assertEquals(8, merged[1].chapterStart)
        assertEquals(17, merged[1].chapterEnd)

        val capped = MultiTtsSlaveProtocol.mergeSameRoleCues(listOf(c1, c2), maxChars = 7)
        assertEquals(2, capped.size)
    }

    @Test
    fun `canMergeCues stops at chapter title sound effect and emotion boundaries`() {
        val base = cue(SpeechRoleType.Narrator, null, emotion = "calm").copy(text = "甲", chapterStart = 0, chapterEnd = 1)
        val next = base.copy(chapterStart = 1, chapterEnd = 2)
        val title = base.copy(isChapterTitle = true, chapterStart = 0, chapterEnd = 0)
        val withFx = next.copy(soundEffect = "door.mp3")
        val otherEmotion = next.copy(emotion = "angry")
        val otherEffect = next.copy(voiceEffect = "echo")
        val gapTooWide = base.copy(chapterStart = 3, chapterEnd = 4)

        assertFalse(MultiTtsSlaveProtocol.canMergeCues(title, next))
        assertFalse(MultiTtsSlaveProtocol.canMergeCues(base, withFx))
        assertFalse(MultiTtsSlaveProtocol.canMergeCues(base, otherEmotion))
        assertFalse(MultiTtsSlaveProtocol.canMergeCues(base, otherEffect))
        assertFalse(MultiTtsSlaveProtocol.canMergeCues(base, gapTooWide))
        assertTrue(MultiTtsSlaveProtocol.canMergeCues(base, next))
    }

    private fun cue(
        roleType: SpeechRoleType,
        characterId: String?,
        characterName: String = "",
        emotion: String = "",
        performance: CharacterPerformanceProfile? = null,
    ): ReadAloudPlaybackCue = ReadAloudPlaybackCue(
        text = "你好",
        chapterStart = 0,
        chapterEnd = 2,
        paragraphIndex = 0,
        voice = null,
        fallbackVoices = emptyList(),
        roleType = roleType,
        characterId = characterId,
        characterName = characterName,
        emotion = emotion,
        characterPerformance = performance,
    )
}
