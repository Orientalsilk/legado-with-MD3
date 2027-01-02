package io.legado.app.ui.book.readaloud

import io.legado.app.ui.book.readaloud.player.ReadAloudVoiceItemUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * 音色选择器纯逻辑属性测试：固定种子生成随机音色/声音池，验证分组是划分、
 * 多池成员不漏不重、池过滤幂等、搜索覆盖全部池、副行不重复 token。
 */
class ReadAloudVoicePickerPropertyTest {

    private val seed = 20270102L
    private val platforms = listOf(
        "" to "",
        "bdetts" to "百度离线",
        "bdotts" to "百度在线",
        "xiaomi" to "小米语音",
        "xinghe" to "小米语音",
        "microsoft" to "微软离线",
        "mstrans" to "微软翻译",
        "edgetts" to "Edge",
        "cloud_gemini" to "Google Gemini",
        "volc" to "火山翻译",
    )
    private val poolUniverse = listOf("男性主角", "女性主角", "男性青年", "女性青年", "女童", "老年配角", "自定义池")

    private fun sampleVoices(random: Random, count: Int): List<ReadAloudVoiceItemUi> {
        return (0 until count).map { i ->
            val (key, name) = platforms[random.nextInt(platforms.size)]
            val poolCount = random.nextInt(4)
            val pools = poolUniverse.shuffled(random).take(poolCount).toSet()
            val singlePool = if (pools.isNotEmpty() && random.nextBoolean()) pools.first() else ""
            ReadAloudVoiceItemUi(
                id = "v$i",
                name = "音色$i-${random.nextInt(1000)}",
                engineType = "system",
                engineId = "org.nobody.multitts",
                engineName = "MultiTTS",
                speakerId = "spk$i",
                platformKey = key,
                platformName = name,
                poolName = singlePool,
                poolNames = pools,
            )
        }
    }

    @Test
    fun platformGroupingIsAPartitionAndDeterministic() {
        repeat(40) { round ->
            val random = Random(seed + round)
            val voices = sampleVoices(random, 1 + random.nextInt(60))
            val first = buildVoiceSections(voices, VoiceGroupMode.Platform)
            val second = buildVoiceSections(voices, VoiceGroupMode.Platform)
            assertEquals("平台分组必须确定性", first, second)
            val flattened = first.flatMap { it.voices }.map { it.id }
            assertEquals("每个音色必须且只能在平台分组出现一次", voices.size, flattened.size)
            assertEquals("平台分组不得丢音色", voices.map { it.id }.toSet(), flattened.toSet())
            assertTrue("分组头不得为空", first.all { it.key.isNotBlank() && it.label.isNotBlank() })
            assertEquals("section key 必须唯一", first.size, first.map { it.key }.toSet().size)
        }
    }

    @Test
    fun roleGroupingExpandsEveryPoolAndSearchCoversAllPools() {
        repeat(40) { round ->
            val random = Random(seed + 100 + round)
            val voices = sampleVoices(random, 1 + random.nextInt(60))
            val sections = buildVoiceSections(voices, VoiceGroupMode.Role)
            val expectedTotal = voices.sumOf { v -> v.effectivePoolNames().size.coerceAtLeast(1) }
            assertEquals("角色分组条目数 = 每个音色池数(空池按其他)", expectedTotal, sections.sumOf { it.voices.size })
            val byId = voices.associateBy { it.id }
            voices.forEach { v ->
                val pools = v.effectivePoolNames()
                if (pools.isEmpty()) {
                    val other = sections.firstOrNull { it.label == "其他" }
                    assertTrue("空池音色必须落在其他分组", other?.voices?.any { it.id == v.id } == true)
                } else {
                    pools.forEach { pool ->
                        val section = sections.firstOrNull { it.key == "pool:$pool" }
                        assertTrue("多池音色必须出现在池 $pool", section?.voices?.any { it.id == v.id } == true)
                        assertEquals("主池标签必须是该音色池之一", true, byId.getValue(v.id).primaryPoolLabel() in pools)
                        assertEquals(
                            "按池搜索必须命中",
                            listOf(v.id),
                            searchVoices(listOf(v), pool).map { it.id },
                        )
                    }
                }
            }
            // 池过滤：trim 不变、与集合包含等价、重复过滤幂等
            val pool = poolUniverse[random.nextInt(poolUniverse.size)]
            val filtered = voices.filterVoicesForPool(" $pool ") { it.effectivePoolNames() }
            assertEquals(voices.filter { pool in it.effectivePoolNames() }.map { it.id }, filtered.map { it.id })
            assertEquals(filtered, filtered.filterVoicesForPool(pool) { it.effectivePoolNames() })
            assertEquals(voices, voices.filterVoicesForPool("   ") { it.effectivePoolNames() })
        }
    }

    @Test
    fun defaultOptionSearchMatchesTrimmedCaseInsensitiveSubstring() {
        val labels = listOf("跟随朗读引擎", "随机", "", "  ", "Microsoft 微软")
        val queries = listOf("引擎", "随机", "microsoft", "微软", " ", "", "不存在")
        labels.forEach { label ->
            queries.forEach { query ->
                val expected = label.trim().isNotEmpty() && query.trim().isNotEmpty() &&
                    label.trim().contains(query.trim(), ignoreCase = true)
                assertEquals("matchesDefaultOption($label,$query)", expected, matchesDefaultOption(label, query))
            }
        }
    }

    @Test
    fun subtitleDoesNotRepeatNameTokensAndHandlesBlankNames() {
        repeat(30) { round ->
            val random = Random(seed + 200 + round)
            val voices = sampleVoices(random, 30)
            voices.forEach { v ->
                val subtitle = voiceSubtitle(v)
                if (subtitle != null) {
                    val tokens = subtitle.split(" · ")
                    assertEquals("副行 token 不应重复", tokens.size, tokens.toSet().size)
                    assertTrue("副行 token 不得重复音色名中已有内容", tokens.none { token ->
                        token.isNotBlank() && v.name.contains(token, ignoreCase = true)
                    })
                    assertTrue("副行 token 不得为空", tokens.all { it.isNotBlank() })
                }
                if (v.platformName.isNotBlank() && v.name.contains(v.platformName, ignoreCase = true) &&
                    (v.poolName.isNotBlank() && v.name.contains(v.poolName, ignoreCase = true))
                ) {
                    assertEquals("名字已包含平台与池时副行应为空", null, subtitle)
                }
            }
        }
        val blankName = ReadAloudVoiceItemUi(id = "x", name = "", engineType = "system", engineId = "e", engineName = "MultiTTS")
        assertFalse(blankName.effectivePoolNames().isNotEmpty())
        assertEquals("", blankName.primaryPoolLabel())
        assertTrue(voiceSubtitle(blankName)?.contains("MultiTTS") == true)
    }
}
