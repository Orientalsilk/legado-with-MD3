package io.legado.app.ui.book.readaloud

import io.legado.app.help.readaloud.cast.VoicePlatformResolver
import io.legado.app.ui.book.readaloud.player.ReadAloudVoiceItemUi
import java.util.Locale

/** 音色列表的两种分组维度：按平台（厂商族）/ 按声音池角色。 */
internal enum class VoiceGroupMode {
    Platform,
    Role,
}

internal data class VoicePlatformKey(
    val key: String,
    val label: String,
)

internal data class VoiceSection(
    val key: String,
    val label: String,
    val voices: List<ReadAloudVoiceItemUi>,
)

/** 声音池顺序：主角/儿童/少年/青年/中年/老年，其次自定义池按名称。 */
internal fun poolOrder(name: String): Int = when {
    name.contains("主角") -> 0
    name.contains("童") -> 1
    name.contains("少年") -> 2
    name.contains("青年") -> 3
    name.contains("中年") -> 4
    name.contains("老年") -> 5
    else -> 6
}

/** 平台分组顺序：MultiTTS 自带离线引擎在前，在线/云端与未知平台在后，组内按名称。 */
internal fun platformOrder(key: String): Int {
    val k = VoicePlatformResolver.canonicalCode(key)
    return when {
        k == "family:baidu" || k.startsWith("bdetts") || k.startsWith("bdotts") -> 0
        k == "family:xiaomi" || k.startsWith("xiaomi") || k == "xinghe" -> 2
        k == "family:xfpeiyin" || k.startsWith("xfpeiyin") -> 3
        k == "family:bytedance" || k.startsWith("volc") -> 4
        k.startsWith("bytedance") || k.startsWith("volcengine") -> 5
        k == "family:microsoft" || k.startsWith("microsoft") || k == "msctts" || k == "ms" -> 6
        k.startsWith("cloud_") -> 7
        k.startsWith("edge") || k == "edgetts" -> 8
        k.startsWith("baidu") -> 9
        k == "family:google" || k.startsWith("ggtrans") -> 12
        k.startsWith("sogou") -> 10
        k.startsWith("vivo") -> 11
        k == "http_aispeech" -> 13
        k == "other" -> 99
        else -> 50
    }
}

/** 平台归类键：platformKey 为空时回退到 platformName（再空则用引擎名），保证不出现空分组头。 */
internal fun platformKeyOf(voice: ReadAloudVoiceItemUi): VoicePlatformKey {
    val family = VoicePlatformResolver.familyOf(
        voice.platformKey,
        voice.platformName.ifBlank { voice.engineName },
    )
    return VoicePlatformKey(key = family.key, label = family.label)
}

/** 音色所属全部声音池名：优先使用多池集合 [ReadAloudVoiceItemUi.poolNames]，兼容仅填 [ReadAloudVoiceItemUi.poolName] 的调用方。 */
internal fun ReadAloudVoiceItemUi.effectivePoolNames(): Set<String> {
    if (poolNames.isNotEmpty()) {
        return poolNames.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }
    val single = poolName.trim()
    return if (single.isNotEmpty()) setOf(single) else emptySet()
}

/** 列表排序用主声音池标签。 */
internal fun ReadAloudVoiceItemUi.primaryPoolLabel(): String =
    poolName.trim().ifBlank {
        effectivePoolNames().minWithOrNull(compareBy({ poolOrder(it) }, { it })).orEmpty()
    }

/**
 * 所有音色选择入口共用的声音池约束：池名非空时只保留池内成员，空池时展示全部。
 * 放在纯逻辑层，避免各入口各自复制过滤条件后出现行为漂移。
 */
internal fun <T> List<T>.filterVoicesForPool(
    pool: String,
    poolNamesOf: (T) -> Set<String>,
): List<T> {
    val targetPool = pool.trim()
    if (targetPool.isEmpty()) return this
    return filter { voice -> poolNamesOf(voice).contains(targetPool) }
}

/** 纯分组/排序逻辑，便于单测；UI 只负责渲染结果。 */
internal fun buildVoiceSections(
    voices: List<ReadAloudVoiceItemUi>,
    groupMode: VoiceGroupMode,
): List<VoiceSection> = when (groupMode) {
    VoiceGroupMode.Platform -> voices
        .groupBy(::platformKeyOf)
        .map { (key, items) ->
            VoiceSection(
                key = key.key,
                label = key.label,
                voices = items.sortedWith(
                    compareBy({ poolOrder(it.primaryPoolLabel()) }, { it.name.lowercase(Locale.ROOT) }),
                ),
            )
        }
        .sortedWith(compareBy({ platformOrder(it.key) }, { it.label }))

    VoiceGroupMode.Role -> voices
        .flatMap { voice ->
            val pools = voice.effectivePoolNames()
            if (pools.isEmpty()) listOf("其他" to voice) else pools.map { it to voice }
        }
        .groupBy({ it.first }, { it.second })
        .map { (pool, items) ->
            VoiceSection(
                key = "pool:$pool",
                label = pool,
                voices = items.sortedWith(
                    compareBy(
                        { platformOrder(it.platformKey.ifBlank { it.engineName }.lowercase(Locale.ROOT)) },
                        { it.name.lowercase(Locale.ROOT) },
                    ),
                ),
            )
        }
        .sortedWith(compareBy({ poolOrder(if (it.label == "其他") "" else it.label) }, { it.label }))
}

/** 全量搜索：音色名、引擎名、平台名/键、厂商族、全部声音池、speakerId 都参与匹配。 */
internal fun searchVoices(voices: List<ReadAloudVoiceItemUi>, query: String): List<ReadAloudVoiceItemUi> {
    if (query.isBlank()) return emptyList()
    return voices.filter { voice ->
        val family = VoicePlatformResolver.familyOf(voice.platformKey, voice.platformName.ifBlank { voice.engineName })
        val pools = voice.effectivePoolNames().toTypedArray()
        VoicePlatformResolver.matchesQuery(
            query,
            voice.name,
            voice.engineName,
            voice.platformName,
            voice.platformKey,
            family.label,
            family.key,
            voice.poolName,
            voice.speakerId,
            *pools,
        )
    }
}

/** 搜索时默认项（「跟随朗读引擎」/「随机」等）是否命中当前关键词。 */
internal fun matchesDefaultOption(label: String, query: String): Boolean {
    val cleanLabel = label.trim()
    val cleanQuery = query.trim()
    return cleanLabel.isNotEmpty() && cleanQuery.isNotEmpty() &&
        cleanLabel.contains(cleanQuery, ignoreCase = true)
}

/** 副行统一为「具体引擎/平台名 · 声音池」，已包含在音色名里的词不重复。 */
internal fun voiceSubtitle(voice: ReadAloudVoiceItemUi): String? {
    val engineToken = voice.platformName.ifBlank { voice.engineName }
    val poolToken = voice.poolName.trim().ifBlank {
        voice.effectivePoolNames().sortedWith(compareBy({ poolOrder(it) }, { it })).joinToString(" / ")
    }
    val tokens = buildList {
        if (engineToken.isNotBlank()) add(engineToken)
        if (poolToken.isNotBlank()) add(poolToken)
    }
    return tokens
        .distinct()
        .filterNot { token ->
            token.isBlank() || voice.name.contains(token, ignoreCase = true)
        }
        .joinToString(" · ")
        .ifBlank { null }
}
