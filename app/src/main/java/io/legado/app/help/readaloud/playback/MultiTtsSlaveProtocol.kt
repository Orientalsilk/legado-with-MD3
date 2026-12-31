package io.legado.app.help.readaloud.playback

import android.os.Bundle
import io.legado.app.domain.model.readaloud.CharacterPerformanceProfile
import io.legado.app.domain.model.readaloud.ReadAloudPlaybackCue
import io.legado.app.domain.model.readaloud.SpeechRoleType

/**
 * Legado  MultiTTS 的从属合成协议。
 *
 * 阅读器是总导演：分句、说话人、角色、情绪、节奏都在这里定；MultiTTS 只按本次
 * TextToSpeech 请求的 extras 发声。其它系统 TTS 引擎会忽略不认识的键，因此无需按
 * 引擎包名做判断。
 */
object MultiTtsSlaveProtocol {
    const val VERSION = "legado-multitts-v1"

    const val KEY_SLAVE = "legado.slave"
    const val KEY_ROLE_NAME = "legado.role.name"
    const val KEY_ROLE_TYPE = "legado.role.type"
    const val KEY_EMOTION = "legado.emotion"
    const val KEY_PAUSE_AFTER_MS = "legado.pause_after_ms"
    const val KEY_STYLE = "legado.style"
    const val KEY_INSTRUCTION = "legado.instruction"
    const val KEY_BOOK_NAME = "legado.book.name"

    /**
     * 导演侧同角色合并发包的默认字数上限：
     * 低于 MiMo 单次建议上限（~500 字），同时把碎句请求数压低约 510 倍，
     * 显著降低 MiMo / Gemini 的 429 限流概率并保持自然上下文停顿。
     */
    const val MAX_MERGED_CHARS = 380

    /**
     * 判断相邻两条 cue 是否允许合并成同一次从属合成请求。
     * 仅在音色、角色、情绪、变声预设完全一致且无音效/章节标题边界时合并。
     */
    fun canMergeCues(
        first: ReadAloudPlaybackCue,
        second: ReadAloudPlaybackCue,
        maxChars: Int = MAX_MERGED_CHARS,
    ): Boolean {
        if (first.isChapterTitle || second.isChapterTitle) return false
        if (first.soundEffect.isNotBlank() || second.soundEffect.isNotBlank()) return false
        if (first.text.isBlank() || second.text.isBlank()) return false
        val gap = second.chapterStart - first.chapterEnd
        if (gap != 0 && gap != 1) return false
        if (first.voice?.id != second.voice?.id || first.voice?.revision != second.voice?.revision) return false
        if (first.fallbackVoices.map { it.id } != second.fallbackVoices.map { it.id }) return false
        if (roleTypeValue(first) != roleTypeValue(second)) return false
        if (first.characterId != second.characterId || first.characterName != second.characterName) return false
        if (first.emotion.trim().lowercase() != second.emotion.trim().lowercase()) return false
        if (first.voiceEffect != second.voiceEffect) return false
        if (first.characterPerformance != second.characterPerformance) return false
        return first.text.length + gap + second.text.length <= maxChars
    }

    /**
     * 将相邻可合并的同角色/同情绪 cue 合并为更少、更完整的请求单元。
     * 保留原集合顺序，并严格维持 [ReadAloudPlaybackCue] 的 `chapterEnd == chapterStart + text.length` 不变式。
     */
    fun mergeSameRoleCues(
        cues: List<ReadAloudPlaybackCue>,
        maxChars: Int = MAX_MERGED_CHARS,
    ): List<ReadAloudPlaybackCue> {
        if (cues.size <= 1) return cues
        val merged = ArrayList<ReadAloudPlaybackCue>(cues.size)
        for (cue in cues) {
            val prev = merged.lastOrNull()
            if (prev != null && canMergeCues(prev, cue, maxChars)) {
                val gap = cue.chapterStart - prev.chapterEnd
                val separator = if (gap == 1) "\n" else ""
                merged[merged.lastIndex] = prev.copy(
                    text = prev.text + separator + cue.text,
                    chapterEnd = cue.chapterEnd,
                )
            } else {
                merged.add(cue)
            }
        }
        return merged
    }

    /**
     * 句间停顿由 Legado 播放/排队层统一控制，所以这里显式传 0，让 MultiTTS 不再
     * 追加自己的标点尾停顿；否则同一段静音会被两边各加一次。
     */
    fun params(
        cue: ReadAloudPlaybackCue?,
        styleOverride: String? = null,
        bookName: String? = null,
    ): Bundle = Bundle().apply {
        putString(KEY_SLAVE, "1")
        putString(KEY_ROLE_NAME, cue?.characterName.orEmpty())
        putString(KEY_ROLE_TYPE, roleTypeValue(cue))
        putString(KEY_EMOTION, cue?.emotion.orEmpty())
        putInt(KEY_PAUSE_AFTER_MS, 0)
        sanitizeBookName(bookName)?.let {
            putString(KEY_BOOK_NAME, it)
        }
        styleFor(cue, styleOverride)?.let {
            putString(KEY_STYLE, it)
        }
        instructionFor(cue?.characterPerformance)?.let {
            putString(KEY_INSTRUCTION, it)
        }
    }

    /**
     * 把阅读器的情绪值显式映射成 MultiTTS 的 provider style。
     *
     * MultiTTS 的接收侧仍会按 [KEY_EMOTION] 推导默认 styleHint；这里额外写
     * [KEY_STYLE] 是为了让显式风格和情绪语义解耦，后续阅读器新增风格时无需改协议。
     * 只映射两边已达成一致的英文 style，不认识的情绪不写，避免把未知值透传给
     * provider 或覆盖掉 MultiTTS 自己的中性配置。
     */
    private fun styleFor(cue: ReadAloudPlaybackCue?, styleOverride: String?): String? {
        styleOverride?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val emotion = cue?.emotion?.trim()?.lowercase().orEmpty()
        return STYLE_BY_EMOTION[emotion]
    }

    private const val MAX_BOOK_NAME_LENGTH = 120
    private val BOOK_NAME_WHITESPACE = Regex("[\\s\\u00A0\\u3000]+")

    /**
     * 压平换行/制表符等空白并截断超长书名，与 MultiTTS 接收侧保持同一口径，
     * 避免异常书源把整段简介塞进 Bundle 和「当前在听」状态。
     */
    private fun sanitizeBookName(raw: String?): String? {
        val collapsed = raw?.replace(BOOK_NAME_WHITESPACE, " ")?.trim().orEmpty()
        if (collapsed.isEmpty()) return null
        if (collapsed.length <= MAX_BOOK_NAME_LENGTH) return collapsed
        var end = MAX_BOOK_NAME_LENGTH
        if (Character.isHighSurrogate(collapsed[end - 1])) end--
        return collapsed.substring(0, end).trim().ifEmpty { null }
    }

    private val STYLE_BY_EMOTION = mapOf(
        "cheerful" to "cheerful",
        "sad" to "sad",
        "angry" to "angry",
        "fearful" to "fearful",
        "surprised" to "surprised",
        "whispering" to "whisper",
        "calm" to "calm",
    )

    private fun roleTypeValue(cue: ReadAloudPlaybackCue?): String {
        if (cue == null) return SpeechRoleType.Narrator.storageValue
        val roleType = cue.roleType
        // 有些旧分析结果只给了角色 id/名字，没标 roleType；有明确角色时按对白处理。
        if (roleType == SpeechRoleType.Unknown &&
            (!cue.characterId.isNullOrBlank() || cue.characterName.isNotBlank())
        ) {
            return SpeechRoleType.Character.storageValue
        }
        return roleType.storageValue
    }

    /** 把阅读器已有的人物设定压成一句可选的表演补充，不传则只按情绪执行。 */
    private fun instructionFor(profile: CharacterPerformanceProfile?): String? {
        if (profile == null) return null
        val parts = buildList {
            profile.role.takeIf { it.isNotBlank() }?.let { add("角色定位：$it") }
            profile.personality.takeIf { it.isNotBlank() }?.let { add("性格：$it") }
        }
        return parts.joinToString("；").takeIf { it.isNotBlank() }?.take(240)
    }
}
