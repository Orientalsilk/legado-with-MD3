package io.legado.app.help.readaloud.cast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoteClassificationTest {

    @Test
    fun `emphasis wrappers and inline short nouns are filtered`() {
        val p1 = "他冷笑一声，所谓“天才”二字不过如此。"
        assertTrue(QuoteClassification.isEmphasisDoubleQuote(p1, p1.indexOf('“'), '“'))

        val p2 = "这里所谓的“规矩”其实早就废了。"
        assertTrue(QuoteClassification.isEmphasisDoubleQuote(p2, p2.indexOf('“'), '“'))

        val p3 = "大家都叫他“老狐狸”，但其实心很软。"
        assertTrue(QuoteClassification.isEmphasisDoubleQuote(p3, p3.indexOf('“'), '“'))
    }

    @Test
    fun `double quote inner thoughts are preserved and marked as thought`() {
        val p1 = "他心想：“这事怕没那么简单。”"
        val pos1 = p1.indexOf('“')
        assertTrue(QuoteClassification.isThoughtDoubleQuote(p1, pos1))
        assertFalse(QuoteClassification.isEmphasisDoubleQuote(p1, pos1, '“'))

        val p2 = "李明暗道：“糟了”"
        val pos2 = p2.indexOf('“')
        assertTrue(QuoteClassification.isThoughtDoubleQuote(p2, pos2))
        assertFalse(QuoteClassification.isEmphasisDoubleQuote(p2, pos2, '“'))
    }

    @Test
    fun `real short dialogue and standalone quotes are preserved`() {
        val p1 = "他说：“走”"
        assertFalse(QuoteClassification.isEmphasisDoubleQuote(p1, p1.indexOf('“'), '“'))

        val p2 = "对面那人冷哼，“滚！”"
        assertFalse(QuoteClassification.isEmphasisDoubleQuote(p2, p2.indexOf('“'), '“'))

        val p3 = "“嗯。”"
        assertFalse(QuoteClassification.isEmphasisDoubleQuote(p3, p3.indexOf('“'), '“'))
    }

    @Test
    fun `single quotes are never handled as double quote emphasis or thought`() {
        val p = "他心想：‘这也太离谱了’"
        val pos = p.indexOf('‘')
        assertFalse(QuoteClassification.isThoughtDoubleQuote(p, pos))
        assertFalse(QuoteClassification.isEmphasisDoubleQuote(p, pos, '‘'))
    }

    @Test
    fun `thought cue must be the clause right before the quote`() {
        // 叙述里先出现「心里」再把对白甩出去的句子：不能判成心声（否则正常对白会被套上混响）
        val p1 = "他看着心里发慌，转头喊道：“快跑！”"
        assertFalse(QuoteClassification.isThoughtDoubleQuote(p1, p1.indexOf('“')))
        assertFalse(QuoteClassification.isEmphasisAnchor(p1, p1.indexOf('“'), '“'))

        val p2 = "她把委屈咽进肚子里，低声道：“没事”"
        assertFalse(QuoteClassification.isThoughtDoubleQuote(p2, p2.indexOf('“')))

        val p3 = "他心念一转，暗自：“这回麻烦了”"
        assertTrue(QuoteClassification.isThoughtDoubleQuote(p3, p3.indexOf('“')))
    }

    @Test
    fun `emphasis anchor helper never swallows single quoted thought`() {
        val p = "他心想：‘这也太离谱了’"
        val pos = p.indexOf('‘')
        assertFalse(QuoteClassification.isEmphasisAnchor(p, pos, '‘'))

        val inline = "大家都叫他“老狐狸”，但其实心很软。"
        assertTrue(QuoteClassification.isEmphasisAnchor(inline, inline.indexOf('“'), '“'))
    }
}
