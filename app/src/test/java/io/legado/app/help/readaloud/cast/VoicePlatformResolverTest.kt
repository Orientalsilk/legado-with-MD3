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
        assertPlatform("bdetts_guoxue24k", "bdetts", "百度离线")
        assertPlatform("bdotts_zh_cn_1", "bdotts", "百度在线")
        assertPlatform("xfpeiyin_xiaoxuan", "xfpeiyin", "讯飞配音")
        // xinghe / msctts 归并到规范键，避免同一平台拆成两组
        assertPlatform("xinghe_xinghe", "xiaomi", "小米语音")
        assertPlatform("xiaomi_xinghe", "xiaomi", "小米语音")
        assertPlatform("msctts_zh-CN-Xiaoxiao", "microsoft", "微软离线")
        assertPlatform("microsoft_translate_zh-CN-Xiaoxiao", "microsoft_translate", "微软翻译")
        assertPlatform("mstrans_zh-CN-YunxiaNeural_1", "microsoft_translate", "微软翻译")
        assertPlatform("微软翻译", "microsoft_translate", "微软翻译")
        assertPlatform("ms_zh-CN-Xiaoxiao", "ms", "微软离线")
        assertPlatform("cloud_custom_voice_1", "cloud_custom", "云端 · custom")
        assertNull(VoicePlatformResolver.platformFromVoiceId("custom_voice"))
        assertNull(VoicePlatformResolver.platformFromVoiceId(""))
    }

    @Test
    fun `groups same company engines into one platform family`() {
        assertEquals(
            VoicePlatformResolver.Platform("family:microsoft", "微软"),
            VoicePlatformResolver.familyOf("microsoft", "微软离线"),
        )
        assertEquals(
            VoicePlatformResolver.Platform("family:microsoft", "微软"),
            VoicePlatformResolver.familyOf("microsoft_translate", "微软翻译"),
        )
        assertEquals(
            VoicePlatformResolver.Platform("family:microsoft", "微软"),
            VoicePlatformResolver.familyOf("edgetts", "Edge"),
        )
        assertEquals(
            VoicePlatformResolver.Platform("family:baidu", "百度"),
            VoicePlatformResolver.familyOf("bdetts", "bdetts"),
        )
        assertEquals(
            VoicePlatformResolver.Platform("family:baidu", "百度"),
            VoicePlatformResolver.familyOf("bdotts", "bdotts"),
        )
        assertEquals(
            VoicePlatformResolver.Platform("family:bytedance", "字节/火山"),
            VoicePlatformResolver.familyOf("bytedance", "字节离线"),
        )
        assertEquals(
            VoicePlatformResolver.Platform("family:bytedance", "字节/火山"),
            VoicePlatformResolver.familyOf("volc_translate", "火山翻译"),
        )
        assertEquals(
            VoicePlatformResolver.Platform("family:xiaomi", "小米"),
            VoicePlatformResolver.familyOf("cloud_mimo", "小米 MiMo"),
        )
        assertEquals(
            VoicePlatformResolver.Platform("family:xfpeiyin", "讯飞"),
            VoicePlatformResolver.familyOf("xfpeiyin", "讯飞配音"),
        )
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

    @Test
    fun `display label prefers concrete multit ts engine over host shell name`() {
        val cases = listOf(
            Triple("mstrans_zh-CN-YunxiaNeural_1", "云夏", "微软翻译"),
            Triple("xiaomi_xiaoai_xinghe_1", "小爱星河", "小米语音"),
            Triple("bdetts_yuan-qi-zheng-tai", "元气正太", "百度离线"),
            Triple("bdotts_zh-CN-XiaoxiaoNeural", "晓晓", "百度在线"),
            Triple("edgetts_zh-CN-YunxiaNeural_1", "云夏", "Edge"),
            Triple("huoshan_tts.other.BV061_streaming_1", "男童-云亦", "火山翻译"),
            Triple("xfpeiyin_ningning_16_1", "宁宁", "讯飞配音"),
        )
        cases.forEach { (speakerId, displayName, expected) ->
            assertEquals(
                expected,
                VoicePlatformResolver.displayLabel(
                    engineType = "system",
                    engineId = VoicePlatformResolver.MULTITTS_PACKAGE,
                    speakerId = speakerId,
                    displayName = displayName,
                    engineName = "MultiTTS",
                ),
            )
        }
        // 没有平台线索的旧 MultiTTS 音色保留原引擎名兜底，不能显示成空白。
        assertEquals(
            "MultiTTS",
            VoicePlatformResolver.displayLabel(
                engineType = "system",
                engineId = VoicePlatformResolver.MULTITTS_PACKAGE,
                speakerId = "mystery_voice",
                displayName = "神秘音色",
                engineName = "MultiTTS",
            ),
        )
    }

    @Test
    fun `family label groups engines by company`() {
        assertEquals("微软", VoicePlatformResolver.familyLabel("microsoft_translate", "微软翻译"))
        assertEquals("微软", VoicePlatformResolver.familyLabel("edgetts", "Edge"))
        assertEquals("百度", VoicePlatformResolver.familyLabel("bdetts", "bdetts"))
        assertEquals("百度", VoicePlatformResolver.familyLabel("bdotts", "bdotts"))
        assertEquals("字节/火山", VoicePlatformResolver.familyLabel("volc_translate", "火山翻译"))
        assertEquals("小米", VoicePlatformResolver.familyLabel("xiaomi", "小米语音"))
    }

    @Test
    fun `shared platform contract stays in sync with multitts`() {
        val lines = javaClass.classLoader!!.getResourceAsStream("platform-naming-contract.tsv")!!
            .bufferedReader(Charsets.UTF_8).readLines()
        lines.drop(1).filter { it.isNotBlank() }.forEach { line ->
            val f = line.split('\t')
            val (alias, canonical, label, familyKey, familyLabel) = f
            assertEquals("canonical for $alias", canonical, VoicePlatformResolver.canonicalCode(alias))
            assertEquals("label for $alias", label, VoicePlatformResolver.labelFor(alias))
            val family = VoicePlatformResolver.familyOf(alias, label)
            assertEquals("family key for $alias", familyKey, family.key)
            assertEquals("family label for $alias", familyLabel, family.label)
        }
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

    @Test
    fun `unmapped engines get distinct other keys so lazy list headers never collide`() {
        val a = VoicePlatformResolver.familyOf("", "MultiTTS")
        val b = VoicePlatformResolver.familyOf("", "系统 TTS")
        val c = VoicePlatformResolver.familyOf("other", "MultiTTS")
        assertEquals("other:MultiTTS", a.key)
        assertEquals("other:系统 TTS", b.key)
        assertEquals(a.key, c.key)
        assertTrue(a.key != b.key)
        assertEquals("other", VoicePlatformResolver.familyOf("", "其他音色").key)
    }

    @Test
    fun `alias prefixes and cloud fallback stay consistent`() {
        assertPlatform("sougou_linglan", "sogou", "搜狗TTS")
        assertPlatform("bytedance_BV107_24k", "bytedance", "字节在线")
        assertEquals(
            "mstrans · 晓晓",
            VoicePlatformResolver.normalizeImportedDisplayName("mstrans_zh-CN-XiaoxiaoNeural", "mstrans · 晓晓"),
        )
        assertEquals(
            "Azure · Xiaoxiao",
            VoicePlatformResolver.normalizeImportedDisplayName("cloud_azure_zh-CN-Xiaoxiao", "Azure · Xiaoxiao"),
        )
        assertEquals(
            "xinghe · 星河",
            VoicePlatformResolver.normalizeImportedDisplayName("xiaomi_xinghe", "xinghe · 星河"),
        )
        assertEquals(
            "sougou · 玲兰",
            VoicePlatformResolver.normalizeImportedDisplayName("sougou_linglan", "sougou · 玲兰"),
        )
        assertNull(VoicePlatformResolver.platformFromDisplayPrefix("云端 · 晓晓"))
        assertEquals("cloud_custom", VoicePlatformResolver.platformFromDisplayPrefix("云端 · custom · 音色")?.key)
        assertNull(VoicePlatformResolver.platformFromVoiceId("volcano_custom"))
    }
}
