package io.legado.app.help.readaloud.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePlatformResolverTest {

    @Test
    fun `resolves platform from multitts speaker id`() {
        assertPlatform("cloud_gemini_Algieba", "cloud_gemini", "Google Gemini")
        assertPlatform("cloud_azure_zh-CN-XiaoxiaoNeural", "cloud_azure", "微软 Azure")
        assertPlatform("cloud_openaicompat_custom_1", "cloud_openaicompat", "OpenAI 兼容")
        assertPlatform("cloud_openai_tts_1", "cloud_openai", "OpenAI")
        assertPlatform("bdetts_guoxue24k", "bdetts", "bdetts")
        assertPlatform("bdotts_zh_cn_1", "bdotts", "bdotts")
        assertPlatform("xfpeiyin_xiaoxuan", "xfpeiyin", "讯飞配音")
        // xinghe / msctts 归并到规范键，避免同一平台拆成两组
        assertPlatform("xinghe_xinghe", "xiaomi", "小米语音")
        assertPlatform("xiaomi_xinghe", "xiaomi", "小米语音")
        assertPlatform("msctts_zh-CN-Xiaoxiao", "microsoft", "微软离线")
        assertPlatform("cloud_custom_voice_1", "cloud_custom", "云端 · custom")
        assertNull(VoicePlatformResolver.platformFromVoiceId("custom_voice"))
        assertNull(VoicePlatformResolver.platformFromVoiceId(""))
    }

    @Test
    fun `falls back to display prefix for old rows`() {
        assertPlatformFromName("bdetts·国学大师24k", "bdetts")
        assertPlatformFromName("讯飞配音•聆万万(男小聪8-12)", "xfpeiyin")
        assertPlatformFromName("Google Gemini · Algieba", "cloud_gemini")
        assertPlatformFromName("小米语音 · 星河", "xiaomi")
        assertNull(VoicePlatformResolver.platformFromDisplayPrefix("Algieba"))
        assertNull(VoicePlatformResolver.platformFromDisplayPrefix("国学大师24k"))
        assertPlatformFromName("云端 · custom · 音色", "cloud_custom")
    }

    @Test
    fun `normalizes only legacy unprefixed import names`() {
        assertEquals(
            "Google Gemini · Algieba",
            VoicePlatformResolver.normalizeImportedDisplayName("cloud_gemini_Algieba", "Algieba"),
        )
        assertEquals(
            "小米语音 · 星河",
            VoicePlatformResolver.normalizeImportedDisplayName("xiaomi_xinghe", "星河"),
        )
        // 已带前缀不二次叠加
        assertEquals(
            "bdetts·国学大师24k",
            VoicePlatformResolver.normalizeImportedDisplayName("bdetts_guoxue24k", "bdetts·国学大师24k"),
        )
        assertEquals(
            "Google Gemini · Algieba",
            VoicePlatformResolver.normalizeImportedDisplayName("cloud_gemini_Algieba", "Google Gemini · Algieba"),
        )
        // 无法识别平台时保持原样
        assertEquals(
            "自定义音色",
            VoicePlatformResolver.normalizeImportedDisplayName("custom_voice", "自定义音色"),
        )
    }

    @Test
    fun `resolves engine fallback for non-multitts voices and null for bare system voices`() {
        val cloud = VoicePlatformResolver.resolve(
            engineType = "cloud_tts",
            engineId = "engine-1",
            speakerId = "zh-CN-XiaoxiaoNeural",
            displayName = "晓晓",
            engineName = "云端晓晓",
        )
        assertEquals("engine:cloud_tts:engine-1", cloud?.key)
        assertEquals("云端晓晓", cloud?.label)
        val systemBare = VoicePlatformResolver.resolve(
            engineType = "system",
            engineId = "",
            speakerId = "zh-cn-x-dandan",
            displayName = "丹丹",
            engineName = "系统 TTS",
        )
        assertNull(systemBare)
        val multittsUnknown = VoicePlatformResolver.resolve(
            engineType = "system",
            engineId = VoicePlatformResolver.MULTITTS_PACKAGE,
            speakerId = "mystery_voice",
            displayName = "神秘音色",
            engineName = "MultiTTS",
        )
        assertNull(multittsUnknown)
    }

    @Test
    fun `searches name platform key engine and speaker id`() {
        assertTrue(VoicePlatformResolver.matchesQuery("  ", "Algieba"))
        assertTrue(VoicePlatformResolver.matchesQuery("algieba", "Google Gemini · Algieba"))
        assertTrue(VoicePlatformResolver.matchesQuery("bdetts", "国学大师24k", "bdetts"))
        assertTrue(VoicePlatformResolver.matchesQuery("小米", "星河", "小米语音"))
        assertTrue(VoicePlatformResolver.matchesQuery("cloud_gemini", "Algieba", "cloud_gemini_Algieba"))
        assertFalse(VoicePlatformResolver.matchesQuery("不存在的平台", "Algieba", "Google Gemini"))
    }

    private fun assertPlatform(voiceId: String, key: String, label: String) {
        val platform = VoicePlatformResolver.platformFromVoiceId(voiceId)
        assertEquals(key, platform?.key)
        assertEquals(label, platform?.label)
    }

    private fun assertPlatformFromName(name: String, key: String) {
        val platform = VoicePlatformResolver.platformFromDisplayPrefix(name)
        assertEquals(key, platform?.key)
    }
}
