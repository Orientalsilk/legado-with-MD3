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