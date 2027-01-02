package io.legado.app.ui.book.readaloud.player

import io.legado.app.domain.model.readaloud.ReadAloudEngineSelection
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.lib.dialogs.SelectItem
import io.legado.app.utils.GSON
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 音色选中判定。
 *
 * 回归背景：HTTP TTS 的 `ttsEngine` 只保存引擎 id，扁平音色列表用引擎 id 判定选中，
 * 导致同一引擎下的所有音色一起显示为已选。
 */
class ReadAloudVoiceSelectionTest {

    private fun httpVoice(speakerId: String, name: String = speakerId.ifBlank { "引擎默认" }) =
        ReadAloudVoice(
            id = "http-${speakerId.ifBlank { "default" }}",
            engineType = ReadAloudVoice.ENGINE_HTTP,
            engineId = "42",
            speakerId = speakerId,
            displayName = name,
        )

    private fun cloudVoice(speakerId: String) = ReadAloudVoice(
        id = "cloud-${speakerId.ifBlank { "default" }}",
        engineType = ReadAloudVoice.ENGINE_CLOUD,
        engineId = "engine-1",
        speakerId = speakerId,
        displayName = "云端音色$speakerId",
    )

    private fun systemVoice(engineId: String, speakerId: String = "") = ReadAloudVoice(
        id = "system-${engineId.ifBlank { "default" }}${speakerId.takeIf { it.isNotBlank() }?.let { "-$it" }.orEmpty()}",
        engineType = ReadAloudVoice.ENGINE_SYSTEM,
        engineId = engineId,
        speakerId = speakerId,
        displayName = if (speakerId.isBlank()) "系统音色" else "系统音色-$speakerId",
    )

    @Test
    fun `http engine without binding highlights only the engine row`() {
        val engineRow = httpVoice(speakerId = "", name = "源 A")
        val speakerA = httpVoice(speakerId = "tone-1")
        val speakerB = httpVoice(speakerId = "tone-2")

        assertTrue(isReadAloudVoiceSelected(engineRow, null, "42"))
        assertFalse(isReadAloudVoiceSelected(speakerA, null, "42"))
        assertFalse(isReadAloudVoiceSelected(speakerB, null, "42"))
    }

    @Test
    fun `http engine value does not match other engines`() {
        assertFalse(isReadAloudVoiceSelected(httpVoice(speakerId = ""), null, "7"))
        assertFalse(isReadAloudVoiceSelected(httpVoice(speakerId = ""), null, null))
    }

    @Test
    fun `narrator binding wins over the engine value`() {
        val engineRow = httpVoice(speakerId = "", name = "源 A")
        val speaker = httpVoice(speakerId = "tone-1")

        assertFalse(isReadAloudVoiceSelected(engineRow, speaker.id, "42"))
        assertTrue(isReadAloudVoiceSelected(speaker, speaker.id, "42"))
    }

    @Test
    fun `cloud engine default selection does not highlight every speaker`() {
        val defaultSelection = GSON.toJson(
            ReadAloudEngineSelection(
                engineType = ReadAloudVoice.ENGINE_CLOUD,
                engineId = "engine-1",
                speakerId = "",
                displayName = "默认",
            )
        )

        assertTrue(isReadAloudVoiceSelected(cloudVoice(""), null, defaultSelection))
        assertFalse(isReadAloudVoiceSelected(cloudVoice("speaker-a"), null, defaultSelection))
        assertFalse(isReadAloudVoiceSelected(cloudVoice("speaker-b"), null, defaultSelection))
    }

    @Test
    fun `cloud speaker selection matches only that speaker`() {
        val selection = GSON.toJson(
            ReadAloudEngineSelection(
                engineType = ReadAloudVoice.ENGINE_CLOUD,
                engineId = "engine-1",
                speakerId = "speaker-a",
                displayName = "音色 A",
            )
        )

        assertTrue(isReadAloudVoiceSelected(cloudVoice("speaker-a"), null, selection))
        assertFalse(isReadAloudVoiceSelected(cloudVoice("speaker-b"), null, selection))
        assertFalse(isReadAloudVoiceSelected(cloudVoice(""), null, selection))
    }

    @Test
    fun `system default row only matches when no engine is configured`() {
        assertTrue(isReadAloudVoiceSelected(systemVoice(""), null, null))

        val selection = GSON.toJson(SelectItem("系统音色", "com.example.tts"))
        assertTrue(isReadAloudVoiceSelected(systemVoice("com.example.tts"), null, selection))
        assertFalse(isReadAloudVoiceSelected(systemVoice(""), null, selection))
    }

    @Test
    fun `system multi speaker engine without binding highlights only engine row`() {
        val selection = GSON.toJson(SelectItem("MultiTTS", "org.nobody.multitts"))
        val engineRow = systemVoice("org.nobody.multitts")
        val speakerA = systemVoice("org.nobody.multitts", "speaker-a")
        val speakerB = systemVoice("org.nobody.multitts", "speaker-b")

        assertTrue(isReadAloudVoiceSelected(engineRow, null, selection))
        assertFalse(isReadAloudVoiceSelected(speakerA, null, selection))
        assertFalse(isReadAloudVoiceSelected(speakerB, null, selection))
    }

    @Test
    fun `system multi speaker engine narrator binding selects only bound speaker`() {
        val selection = GSON.toJson(SelectItem("MultiTTS", "org.nobody.multitts"))
        val engineRow = systemVoice("org.nobody.multitts")
        val speakerA = systemVoice("org.nobody.multitts", "speaker-a")
        val speakerB = systemVoice("org.nobody.multitts", "speaker-b")

        assertFalse(isReadAloudVoiceSelected(engineRow, speakerA.id, selection))
        assertTrue(isReadAloudVoiceSelected(speakerA, speakerA.id, selection))
        assertFalse(isReadAloudVoiceSelected(speakerB, speakerA.id, selection))
    }
}
