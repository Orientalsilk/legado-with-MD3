package io.legado.app.help.readaloud.cast

import io.legado.app.data.entities.ChapterRoleAssignment
import org.junit.Assert.assertEquals
import org.junit.Test

class AiCastDialogStatsTest {

    @Test
    fun countsOnlyAssignmentsWithinCurrentDialogueRange() {
        val rows = listOf(
            assignment(0, "a", "角色甲"),
            assignment(1, "b", "角色乙"),
            assignment(3, "c", "角色丙"),
            assignment(36, "old", "旧正文角色"),
        )

        assertEquals(2, countValidChapterAssignments(rows, eligibleOrdinals = setOf(0, 1)))
    }

    @Test
    fun ignoresRowsWithoutARealCharacter() {
        val rows = listOf(
            assignment(0, "", "角色甲"),
            assignment(1, "b", ""),
            assignment(2, "c", "角色丙"),
        )

        assertEquals(1, countValidChapterAssignments(rows, eligibleOrdinals = setOf(0, 1, 2)))
    }

    @Test
    fun zeroDialogueAnchorsNeverCountsAssignments() {
        assertEquals(
            0,
            countValidChapterAssignments(
                listOf(assignment(0, "a", "角色甲")),
                eligibleOrdinals = emptySet(),
            ),
        )
    }

    /** 表强调的双引号（不进入 AI 分配）也消耗锚点序号：它后面的正常对白序号有空洞，不能被范围裁掉。 */
    @Test
    fun emphasisAnchorsConsumeOrdinalsButAreNotCountedOrDropped() {
        val paragraphs = listOf(
            "他说：“第一句。”",
            "他冷笑一声，所谓“天才”二字不过如此。",
            "她点头：“第二句。”",
        )
        val eligible = assignableCastOrdinals(paragraphs)
        assertEquals(setOf(0, 2), eligible)

        val rows = listOf(
            assignment(0, "a", "角色甲"),
            assignment(2, "b", "角色乙"),
        )
        // 序号 2 在旧的 0 until 2 范围里会被裁掉，界面永远显示 1/2；按可分配集合统计才是 2/2
        assertEquals(2, countValidChapterAssignments(rows, eligible))
        assertEquals(2, eligible.size)
    }

    @Test
    fun singleQuotedThoughtAnchorsStayAssignable() {
        val paragraphs = listOf("他心想：‘这也太离谱了’")
        assertEquals(setOf(0), assignableCastOrdinals(paragraphs))
    }

    private fun assignment(
        ordinal: Int,
        characterId: String,
        characterName: String,
    ) = ChapterRoleAssignment(
        bookUrl = "stats-test",
        chapterIndex = 0,
        quoteOrdinal = ordinal,
        characterId = characterId,
        characterName = characterName,
    )
}