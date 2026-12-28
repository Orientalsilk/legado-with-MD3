package io.legado.app.help.readaloud.cast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 防止默认提示词与遗漏补问重新退化成「每个锚点都必须猜一个人」。
 *
 * 这里验证的是提示词契约，不代表真实模型识别准确率；真实语料评测仍需单独执行。
 */
class AiCastPromptSafetyTest {

    @Test
    fun `default assignment policy prefers evidence over forced coverage`() {
        assertTrue(AiCastPresetStore.DEFAULT_REQUIREMENT.contains("允许漏分"))
        assertFalse(AiCastPresetStore.DEFAULT_REQUIREMENT.contains("逐条必答"))
        assertTrue(AiCastPresetStore.DEFAULT_JUDGMENT_RULES.contains("证据不足以确认唯一人物时留空"))
        assertFalse(AiCastPresetStore.DEFAULT_JUDGMENT_RULES.contains("也要在候选里挑一个"))
        assertTrue(AiCastPresetStore.DEFAULT_CONTRACT.contains("无法可靠判断的 pending 不要猜测"))
    }

    @Test
    fun `missing-anchor retry does not force a guess or override selected policy`() {
        assertTrue(MISSING_CAST_RETRY_INSTRUCTION.contains("严格遵守当前分配要求"))
        assertTrue(MISSING_CAST_RETRY_INSTRUCTION.contains("不要为了补齐数量而猜测"))
        assertFalse(MISSING_CAST_RETRY_INSTRUCTION.contains("必须逐个输出"))
        assertFalse(MISSING_CAST_RETRY_INSTRUCTION.contains("即使说话人不确定"))
    }
}
