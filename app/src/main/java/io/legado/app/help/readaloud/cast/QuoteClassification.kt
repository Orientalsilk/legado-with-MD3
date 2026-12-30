package io.legado.app.help.readaloud.cast

import io.legado.app.feature.reader.core.cast.CastMarkers

/**
 * 双引号的轻量本地分类（零联网、不改锚点序号）：
 * 1. 内心活动双引号（如 `他心想：“…”` / `暗道：“…”`）：保留给对应角色，并标记为心声以自动套「心声混响」。
 * 2. 表强调的非对白双引号（如 `所谓“天才”二字` 或夹在叙述中 `< 6` 字且无句末标点的短词）：
 *    从 AI 分角 pending 中过滤掉，直接留给旁白朗读，不浪费 token、也不误配给角色。
 */
internal object QuoteClassification {

    /** 内心活动提示词（匹配引号前同句短窗口）。 */
    private val THOUGHT_CUES = listOf(
        "不由得想", "不禁想", "心下暗道", "心中暗道", "心里暗道",
        "心想", "暗想", "暗道", "暗自", "心里", "心中", "心头",
        "心底", "心念", "腹诽", "默念", "心下", "脑海里", "脑海中",
        "嘀咕", "心说",
    )

    /** 明显说话动词（避免误伤 `他说：“走”` 这类短真对白）。 */
    private val SPEECH_CUES = listOf(
        "说道", "问道", "答道", "喊道", "叫道", "吼道", "笑道", "骂道",
        "叹道", "冷笑道", "低声道", "轻声道", "沉声道", "开口道", "回道",
        "喝道", "怒道", "冷声", "低声", "轻声", "沉声", "开口",
        "说", "道", "问", "答", "喊", "叫", "吼", "笑", "骂", "叹", "喝", "哼",
    )

    /** 强调/术语/称谓后缀（紧跟闭引号后 0–2 字）。 */
    private val EMPHASIS_SUFFIXES = listOf(
        "两个字", "三个字", "四个字", "二字", "几字", "字样",
        "这个词", "一词", "之称", "的称号", "的名号", "的外号",
    )

    /** 句末标点：带这些标点的短引号按真对白/完整表达保留，不当强调词过滤。 */
    private val SENTENCE_ENDINGS = setOf('。', '！', '？', '!', '?', '…', '~', '～')

    private const val LOOKBACK_CHARS = 20
    private const val MAX_INLINE_EMPHASIS_LEN = 5

    /** 判断 `paragraph[openPos]` 这个开双引号是否表示人物内心活动。 */
    fun isThoughtDoubleQuote(paragraph: String, openPos: Int): Boolean {
        if (openPos <= 0 || openPos >= paragraph.length) return false
        val ch = paragraph[openPos]
        if (ch in CastMarkers.SingleQuoteOpens) return false
        val prefix = recentClauseBefore(paragraph, openPos)
        if (prefix.isEmpty()) return false
        // 只认**紧贴引号收尾**的念头提示语（「他心想：」「她心里暗道，」）：它把引号当宾语。
        // 原先用 prefix.contains(…)，叙述里先出现「心里/心中」再把对白甩出去的句子
        // （「他看着心里发慌，转头喊道：“快跑！”」）会被误判成心声、平白套上混响。
        val cue = clauseTailBeforeQuote(prefix)
        return cue.isNotEmpty() && THOUGHT_CUES.any { cue.endsWith(it) }
    }

    /**
     * 这个开引号是不是「表强调、留给旁白」的锚点（单引号心声永不算）。
     *
     * AI 分配、章节统计（[AiCastDialogStats]）与正文未分配占位胶囊（ReaderChapterBlockMeasurer）
     * 必须共用这一条规则：任何一处漏掉，都会出现「永远分不完的锚点」或「强调词后面挂个未分配气泡」。
     */
    fun isEmphasisAnchor(paragraph: String, openPos: Int, openChar: Char): Boolean =
        openChar !in CastMarkers.SingleQuoteOpens && isEmphasisDoubleQuote(paragraph, openPos, openChar)

    /**
     * 判断 `paragraph[openPos]` 这个开双引号是否为表强调/专有名词的非对白引用。
     *
     * 安全边界：
     * - 单引号（心声）永不过滤；
     * - 内心活动双引号（[isThoughtDoubleQuote]）永不过滤；
     * - 独立成段开头（引号前只有空白）永不过滤；
     * - 带句末标点（`。？！…!?\~～`）或前文紧邻说话动词的短引号永不过滤；
     * - 找不到闭引号（跨段引号）永不过滤。
     */
    fun isEmphasisDoubleQuote(paragraph: String, openPos: Int, openChar: Char): Boolean {
        if (openPos < 0 || openPos >= paragraph.length) return false
        if (openChar in CastMarkers.SingleQuoteOpens) return false
        if (isThoughtDoubleQuote(paragraph, openPos)) return false

        val closeChar = CastMarkers.QuotePairs.firstOrNull { (open, _) -> open == openChar }?.second
            ?: return false
        val closePos = paragraph.indexOf(closeChar, startIndex = openPos + 1)
        if (closePos <= openPos) return false

        val inner = paragraph.substring(openPos + 1, closePos).trim()
        if (inner.isEmpty()) return false

        val beforeAll = paragraph.substring(0, openPos).trim()
        val afterAll = paragraph.substring(closePos + 1).trimStart()

        // 1. 显式强调包装：`所谓“XX”` / `“XX”二字` / `“XX”这个词`
        val clauseBefore = recentClauseBefore(paragraph, openPos)
        if (clauseBefore.endsWith("所谓")) return true
        if (EMPHASIS_SUFFIXES.any { afterAll.startsWith(it) }) return true

        // 2. 独立成段或引号前没有叙述文字：按正常对白保留
        if (beforeAll.isEmpty()) return false

        // 3. 含句末标点：按完整台词保留
        if (inner.any { it in SENTENCE_ENDINGS }) return false

        // 3.5. 紧跟冒号引导的引号（如 `说了句：“没事”` / `看着她：“你来了”`）：按真对白保留
        if (beforeAll.endsWith('：') || beforeAll.endsWith(':')) return false

        // 4. 前文末尾带明显说话动词（如 `他说：“走”`）：保留给角色
        val trimmedClause = clauseBefore.trimEnd('：', ':', '，', ',', '、', '—', '-', ' ')
        if (SPEECH_CUES.any { trimmedClause.endsWith(it) }) return false

        // 5. 嵌在叙述句中的短引号（< 6 字、无句末标点、无说话/心声提示）：按强调词归旁白
        return inner.length <= MAX_INLINE_EMPHASIS_LEN
    }

    /** 取开引号前最多 [LOOKBACK_CHARS] 个字符，遇到上一句句末标点即截断避免跨句误判。 */
    private fun recentClauseBefore(paragraph: String, openPos: Int): String {
        val start = (openPos - LOOKBACK_CHARS).coerceAtLeast(0)
        var cut = start
        for (i in openPos - 1 downTo start) {
            if (paragraph[i] in SENTENCE_ENDINGS) {
                cut = i + 1
                break
            }
        }
        return paragraph.substring(cut, openPos).trim()
    }

    /** 子句分隔符：取引号前最后一个子句（「转头喊道：“…”」里的「转头喊道」）。 */
    private const val CUE_CLAUSE_SEPARATORS = "，,；;：:、\n"

    /** 提示语与引号之间可能夹的标点/空白（「他心想： “…”」「她心里暗道，」）。 */
    private const val CUE_TRAILING_TRIM = "：:，,、；;—-\t "

    private fun clauseTailBeforeQuote(prefix: String): String {
        var end = prefix.length
        while (end > 0 && (prefix[end - 1] in CUE_TRAILING_TRIM || prefix[end - 1].isWhitespace())) end--
        var start = end
        while (start > 0 && prefix[start - 1] !in CUE_CLAUSE_SEPARATORS) start--
        return prefix.substring(start, end)
    }
}
