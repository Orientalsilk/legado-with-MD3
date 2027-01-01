package io.legado.app.help.readaloud.cast

import io.legado.app.domain.model.readaloud.ReadAloudVoice
import java.util.Locale

/**
 * 音色平台归类（MultiTTS 离线/在线引擎 + 其它朗读引擎共用）。
 *
 * 平台信息的权威来源是 MultiTTS 的 speakerId（也就是 voice_pool.yaml 的 `value`），例如
 * `cloud_gemini_Algieba` → Google Gemini、`bdetts_xxx` → bdetts、`xiaomi_xxx` → 小米语音。
 * 老数据没有统一平台前缀时，再从 displayName 的「平台 · 音色名」前缀兜底识别。
 * 规则与 MultiTTS 侧 [VoicePlatformNaming] 保持一致（两边各自维护一份纯 Kotlin/Java 实现，
 * 因为两个项目互相独立、没有代码依赖）。
 */
object VoicePlatformResolver {

    const val MULTITTS_PACKAGE = "org.nobody.multitts"

    data class Platform(
        val key: String,
        val label: String,
    )

    /** 按最长前缀优先排列，匹配时要求后面是结尾或边界分隔符。 */
    private val KNOWN_CODES = listOf(
        "cloud_openaicompat",
        "cloud_openai_compat",
        "cloud_volcengine",
        "cloud_dashscope",
        "cloud_alibaba",
        "cloud_fishaudio",
        "cloud_fish",
        "cloud_gemini",
        "cloud_azure",
        "cloud_polly",
        "cloud_mimo",
        "cloud_zhipu",
        "cloud_openai",
        "microsoft_translate",
        "ms_translate",
        "mstranslate",
        "mstrans",
        "volc_translate",
        "http_aispeech",
        "xfpeiyin",
        "bingtts",
        "microsoft",
        "msctts",
        "bytedance",
        "edgetts",
        "xiaomi",
        "xinghe",
        "bdetts",
        "bdotts",
        "baidu",
        "sogou",
        "sougou",
        "vivo",
        "ggtrans",
        "ms",
    )

    private val CODE_ALIASES = mapOf(
        "xinghe" to "xiaomi",
        "msctts" to "microsoft",
        "ms_translate" to "microsoft_translate",
        "mstranslate" to "microsoft_translate",
        "mstrans" to "microsoft_translate",
        "bingtts" to "microsoft_translate",
        "cloud_alibaba" to "cloud_dashscope",
        "cloud_fish" to "cloud_fishaudio",
        "cloud_openai_compat" to "cloud_openaicompat",
        "sougou" to "sogou",
    )

    private val PLATFORM_LABELS = linkedMapOf(
        "xfpeiyin" to "讯飞配音",
        "volc_translate" to "火山翻译",
        "bdetts" to "bdetts",
        "bdotts" to "bdotts",
        "bytedance" to "字节在线",
        "microsoft" to "微软离线",
        "ms" to "微软离线",
        "microsoft_translate" to "微软翻译",
        "xiaomi" to "小米语音",
        "edgetts" to "Edge",
        "baidu" to "百度",
        "sogou" to "搜狗TTS",
        "vivo" to "vivo",
        "ggtrans" to "Google",
        "http_aispeech" to "爱吆语音",
        "cloud_dashscope" to "阿里云百炼",
        "cloud_mimo" to "小米 MiMo",
        "cloud_fishaudio" to "Fish Audio",
        "cloud_azure" to "微软 Azure",
        "cloud_polly" to "Amazon Polly",
        "cloud_volcengine" to "火山引擎",
        "cloud_gemini" to "Google Gemini",
        "cloud_zhipu" to "智谱 GLM",
        "cloud_openaicompat" to "OpenAI 兼容",
        "cloud_openai" to "OpenAI",
    )

    /** 所属公司/品牌分组：同一家公司的在线、离线、翻译引擎合并为一组，副行仍显示具体引擎名。 */
    fun familyOf(platformKey: String, platformLabel: String): Platform {
        val canonical = canonicalCode(platformKey)
        if (canonical.isEmpty() || canonical == "other") {
            val label = platformLabel.trim().ifBlank { "其他音色" }
            // 「other」下可能混着多个未映射引擎（不同 engineName）：键必须按显示名区分，
            // 否则 LazyColumn 会出现两个 key 相同的分组头并直接崩溃。
            val key = if (label == "其他音色") "other" else "other:$label"
            return Platform(key, label)
        }
        val familyKey = when {
            canonical == "family:microsoft" || canonical in MICROSOFT_FAMILY -> "family:microsoft"
            canonical == "family:baidu" || canonical in BAIDU_FAMILY -> "family:baidu"
            canonical == "family:bytedance" || canonical in BYTEDANCE_FAMILY || canonical.contains("huoshan") -> "family:bytedance"
            canonical == "family:xiaomi" || canonical in XIAOMI_FAMILY -> "family:xiaomi"
            canonical == "family:xfpeiyin" || canonical == "xfpeiyin" -> "family:xfpeiyin"
            canonical == "family:google" || canonical in GOOGLE_FAMILY -> "family:google"
            !canonical.startsWith("engine:") && !canonical.startsWith("family:") && canonical != "other" &&
                PLATFORM_LABELS.containsKey(canonical) -> canonical
            else -> canonical
        }
        val familyLabel = when (familyKey) {
            "family:microsoft" -> "微软"
            "family:baidu" -> "百度"
            "family:bytedance" -> "字节/火山"
            "family:xiaomi" -> "小米"
            "family:xfpeiyin" -> "讯飞"
            "family:google" -> "Google"
            else -> platformLabel.trim().ifBlank { labelFor(familyKey) }.ifBlank { "其他音色" }
        }
        return Platform(familyKey, familyLabel)
    }

    private val MICROSOFT_FAMILY = setOf(
        "microsoft", "microsoft_translate", "edgetts", "cloud_azure", "ms",
    )
    private val BAIDU_FAMILY = setOf("bdetts", "bdotts", "baidu")
    private val BYTEDANCE_FAMILY = setOf("bytedance", "volc_translate", "volc", "cloud_volcengine")
    private val XIAOMI_FAMILY = setOf("xiaomi", "cloud_mimo")
    private val GOOGLE_FAMILY = setOf("ggtrans", "cloud_gemini")

    /** 从名称前缀反查平台用：包含平台键与中文标签，长的优先避免短前缀误吃。 */
    private val PREFIX_TOKENS: List<Pair<String, String>> = buildList {
        PLATFORM_LABELS.forEach { (code, label) -> add(label.lowercase(Locale.ROOT) to code) }
        CODE_ALIASES.forEach { (alias, canonical) -> add(alias.lowercase(Locale.ROOT) to canonical) }
        KNOWN_CODES.forEach { add(it.lowercase(Locale.ROOT) to canonicalCode(it)) }
        add("gemini" to "cloud_gemini")
        add("azure" to "cloud_azure")
        add("volcengine" to "cloud_volcengine")
        add("dashscope" to "cloud_dashscope")
        add("aliyun" to "cloud_dashscope")
        add("fish" to "cloud_fishaudio")
        add("openai兼容" to "cloud_openaicompat")
        add("微软翻译" to "microsoft_translate")
        add("小米" to "xiaomi")
        add("讯飞" to "xfpeiyin")
        add("微软" to "microsoft")
        add("火山" to "volc_translate")
    }.distinctBy { it.first }
        .sortedByDescending { it.first.length }

    private val CLOUD_UNKNOWN_PREFIX = "cloud_"

    fun canonicalCode(code: String?): String {
        val c = code?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (c.isEmpty()) return ""
        return CODE_ALIASES[c] ?: c
    }

    fun labelFor(code: String): String {
        val canonical = canonicalCode(code)
        if (canonical.isEmpty()) return ""
        PLATFORM_LABELS[canonical]?.let { return it }
        if (canonical == "volc_translate" || canonical == "volc") return "火山翻译"
        if (canonical.startsWith(CLOUD_UNKNOWN_PREFIX)) {
            val token = canonical.removePrefix(CLOUD_UNKNOWN_PREFIX).trim()
            return if (token.isEmpty() || token == canonical) "云端引擎" else "云端 · $token"
        }
        return canonical
    }

    /** 从 MultiTTS 的 speakerId（voice_pool.yaml 的 value）解析平台。 */
    fun platformFromVoiceId(voiceId: String?): Platform? {
        val raw = voiceId?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val lower = raw.lowercase(Locale.ROOT)
        val bare = if (lower.startsWith("cloud:")) lower.removePrefix("cloud:") else lower
        for (code in KNOWN_CODES) {
            if (matchesCode(bare, code)) return platformOf(code)
        }
        if (isVolcFamilyToken(bare)) return platformOf("volc_translate")
        if (bare.startsWith(CLOUD_UNKNOWN_PREFIX)) {
            val second = bare.indexOf('_', CLOUD_UNKNOWN_PREFIX.length)
            val token = if (second > CLOUD_UNKNOWN_PREFIX.length) {
                bare.substring(0, second)
            } else {
                bare
            }
            if (token.length > CLOUD_UNKNOWN_PREFIX.length) return platformOf(token)
        }
        // 旧数据/宿主 voiceId 直接写中文引擎名（如 value=微软翻译）
        platformFromDisplayPrefix(raw)?.let { return it }
        return null
    }

    /** 从「平台 · 音色名」显示前缀识别平台（只用于老数据兜底）。 */
    fun platformFromDisplayPrefix(displayName: String?): Platform? {
        val raw = displayName?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val lower = raw.lowercase(Locale.ROOT)
        // 未收录的 cloud 引擎统一显示为「云端 · <token>」，老数据前缀按 cloud_<token> 还原。
        val cloudLabel = "云端"
        if (lower.startsWith(cloudLabel) && isBoundary(lower, cloudLabel.length)) {
            val rest = raw.substring(cloudLabel.length)
                .trimStart(' ', '\u3000', '·', '•', ':', '：', '|', '｜', '-')
            val token = rest.takeWhile { c ->
                c != ' ' && c != '\u3000' && c != '·' && c != '•' && c != ':' &&
                    c != '：' && c != '|' && c != '｜' && c != '_'
            }.trim().lowercase(Locale.ROOT)
            // 只把 ASCII 引擎 token（如 cloud_mytts）还原成平台；避免「云端 · 晓晓」被当成假平台 cloud_晓晓。
            if (token.isNotEmpty() && token != "引擎" && token.all {
                    it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '.'
                }) {
                return platformOf("$CLOUD_UNKNOWN_PREFIX$token")
            }
        }
        for ((token, code) in PREFIX_TOKENS) {
            if (!lower.startsWith(token)) continue
            if (!isBoundary(lower, token.length)) continue
            return platformOf(code)
        }
        return null
    }

    /**
     * 统一入口：优先 speakerId，其次显示名前缀；MultiTTS 以外的系统/云/HTTP 引擎按引擎自身分组，
     * 这样混合候选列表里也不会把所有非 MultiTTS 音色混进「其他」。
     */
    fun resolve(
        engineType: String,
        engineId: String,
        speakerId: String,
        displayName: String,
        engineName: String,
    ): Platform? {
        platformFromVoiceId(speakerId)?.let { return it }
        platformFromDisplayPrefix(displayName)?.let { return it }
        if (engineType == ReadAloudVoice.ENGINE_SYSTEM) {
            if (engineId == MULTITTS_PACKAGE || engineId.startsWith("$MULTITTS_PACKAGE.")) return null
            if (engineId.isBlank()) return null
            return Platform(
                key = "engine:$engineType:$engineId",
                label = engineName.ifBlank { engineId },
            )
        }
        val label = engineName.ifBlank { engineId }.ifBlank { "其他音色" }
        return Platform(key = "engine:$engineType:$engineId", label = label)
    }

    /**
     * 统一给界面副行/候选列表用的「具体引擎名」：MultiTTS 音色按 speakerId/名称前缀解析到
     * 小米语音 / 微软翻译 / Edge / bdetts 等具体引擎，不再把宿主壳名「MultiTTS」当引擎名；
     * 其它系统/云/HTTP 引擎回落到引擎自身显示名。
     */
    fun displayLabel(
        engineType: String,
        engineId: String,
        speakerId: String,
        displayName: String,
        engineName: String,
    ): String {
        val resolved = resolve(
            engineType = engineType,
            engineId = engineId,
            speakerId = speakerId,
            displayName = displayName,
            engineName = engineName,
        )?.label?.trim().orEmpty()
        if (resolved.isNotEmpty() && resolved != "其他音色") return resolved
        return engineName.trim().ifBlank { engineId.trim() }.ifBlank { "其他音色" }
    }

    /** 所属公司/品牌分组标签，供角色配音等下拉选择按公司归组（与选择音色页一致）。 */
    fun familyLabel(platformKey: String, platformName: String): String =
        familyOf(platformKey, platformName).label

    /** 导入 MultiTTS 时把老数据里没带平台前缀的名称补成统一格式；已带前缀时原样返回。 */
    fun normalizeImportedDisplayName(speakerId: String, displayName: String): String {
        val raw = displayName.trim()
        if (raw.isEmpty()) return raw
        val platform = platformFromVoiceId(speakerId) ?: platformFromDisplayPrefix(raw) ?: return raw
        if (hasPlatformPrefix(raw, platform)) return raw
        if (raw.equals(platform.key, ignoreCase = true) || raw.equals(platform.label, ignoreCase = true)) {
            return raw
        }
        return "${platform.label} · $raw"
    }

    fun hasPlatformPrefix(name: String, platform: Platform): Boolean {
        val trimmed = name.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        val label = platform.label.lowercase(Locale.ROOT)
        val key = platform.key.lowercase(Locale.ROOT)
        if (equalsOrPrefixed(lower, label) || equalsOrPrefixed(lower, key)) return true
        // 名称前缀可能是别名（mstrans / Azure / xinghe / sougou…），统一反查规范平台键再比较，
        // 否则 normalizeImportedDisplayName 会叠成「微软翻译 · mstrans · 晓晓」。
        val prefix = namePlatformPrefix(trimmed) ?: return false
        val prefixPlatform = platformFromVoiceId(prefix) ?: platformFromDisplayPrefix(prefix) ?: return false
        return canonicalCode(prefixPlatform.key) == canonicalCode(platform.key)
    }

    private fun namePlatformPrefix(name: String): String? {
        val separators = listOf(" · ", " • ", "•", "·", "｜", "|")
        var idx = -1
        for (sep in separators) {
            val i = name.indexOf(sep)
            if (i > 0 && (idx < 0 || i < idx)) idx = i
        }
        if (idx <= 0 || idx >= name.length - 1) return null
        val prefix = name.substring(0, idx).trim()
        if (prefix.isEmpty() || prefix.length > 32 || prefix.contains("-") || prefix.contains("_")) return null
        return prefix
    }

    private fun isVolcFamilyToken(bare: String): Boolean {
        if (bare == "volc" || bare == "huoshan") return true
        if (bare.startsWith("volc_") || bare.startsWith("volc-") || bare.startsWith("volc.") ||
            bare.startsWith("volctranslate")
        ) return true
        return bare.startsWith("huoshan_") || bare.startsWith("huoshan-") || bare.startsWith("huoshan.")
    }

    /** 搜索匹配：平台名、平台键、引擎名、音色名、speakerId 都可搜。 */
    fun matchesQuery(query: String, vararg fields: String?): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return fields.any { field -> field?.contains(q, ignoreCase = true) == true }
    }

    private fun platformOf(code: String): Platform {
        val canonical = canonicalCode(code)
        return Platform(canonical, labelFor(canonical))
    }

    private fun matchesCode(lowerId: String, code: String): Boolean {
        if (!lowerId.startsWith(code)) return false
        if (lowerId.length == code.length) return true
        return isBoundary(lowerId, code.length)
    }

    private fun isBoundary(text: String, index: Int): Boolean {
        if (index >= text.length) return true
        val c = text[index]
        return c == '_' || c == ':' || c == '-' || c == '.' || c == '·' || c == '•' ||
            c == '：' || c == '|' || c == '｜' || c == ' ' || c == '\u3000'
    }

    private fun equalsOrPrefixed(lowerName: String, token: String): Boolean {
        if (token.isEmpty() || !lowerName.startsWith(token)) return false
        return isBoundary(lowerName, token.length)
    }
}
