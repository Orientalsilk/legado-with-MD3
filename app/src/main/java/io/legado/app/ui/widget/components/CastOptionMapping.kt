package io.legado.app.ui.widget.components

import io.legado.app.help.readaloud.cast.VoicePlatformResolver

/**
 * 音色下拉候选项的统一口径（角色分配 / 角色配音编辑 / 旁白音色编辑三处共用）。
 *
 * - 分组头按厂商族（微软 / 百度 / 字节·火山 / Google …），同一公司的在线、离线、翻译引擎合并；
 * - 行内标签带具体引擎/平台后缀 `音色名 · 平台名`，音色名里已经包含平台名时不重复拼接；
 * - 搜索文本统一汇总平台键、平台名、厂商族、引擎名、speakerId 等字段。
 */
fun voiceCastOption(
    key: String,
    displayName: String,
    platformKey: String = "",
    platformName: String = "",
    engineName: String = "",
    searchText: String = "",
    extraSearch: String = "",
): CastOption {
    val platform = platformName.trim().ifBlank { engineName.trim() }
    val family = VoicePlatformResolver.familyOf(platformKey, platform).label
    val base = displayName.trim().ifBlank { key }
    val label = if (platform.isBlank() || base.contains(platform, ignoreCase = true)) {
        base
    } else {
        "$base · $platform"
    }
    val search = listOf(platformKey, platformName, engineName, family, searchText, extraSearch)
        .filter { it.isNotBlank() }
        .joinToString(" ")
    return CastOption(
        key = key,
        label = label,
        group = family,
        searchText = search,
    )
}
