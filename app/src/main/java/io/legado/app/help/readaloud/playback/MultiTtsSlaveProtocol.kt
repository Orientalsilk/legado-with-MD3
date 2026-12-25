package io.legado.app.help.readaloud.playback

import android.os.Bundle
import io.legado.app.domain.model.readaloud.CharacterPerformanceProfile
import io.legado.app.domain.model.readaloud.ReadAloudPlaybackCue
import io.legado.app.domain.model.readaloud.SpeechRoleType

/**
 * Legado → MultiTTS 的从属合成协议。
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

    /**
     * 句间停顿由 Legado 播放/排队层统一控制，所以这里显式传 0，让 MultiTTS 不再
     * 追加自己的标点尾停顿；否则同一段静音会被两边各加一次。
     */
    fun params(cue: ReadAloudPlaybackCue?): Bundle = Bundle().apply {
        putString(KEY_SLAVE, "1")
        putString(KEY_ROLE_NAME, cue?.characterName.orEmpty())
        putString(KEY_ROLE_TYPE, roleTypeValue(cue))
        putString(KEY_EMOTION, cue?.emotion.orEmpty())
        putInt(KEY_PAUSE_AFTER_MS, 0)
        instructionFor(cue?.characterPerformance)?.let {
            putString(KEY_INSTRUCTION, it)
        }
    }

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