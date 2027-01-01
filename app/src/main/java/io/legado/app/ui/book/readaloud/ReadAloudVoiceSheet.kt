package io.legado.app.ui.book.readaloud

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.help.readaloud.cast.VoicePlatformResolver
import io.legado.app.ui.book.readaloud.player.ReadAloudVoiceItemUi
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.SearchBar
import io.legado.app.ui.widget.components.button.ToggleChip
import io.legado.app.ui.widget.components.button.series.MediumTonalButton
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.icon.AppIcons
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.settingItem.TinyClickableSettingItem
import io.legado.app.ui.widget.components.text.AppText
import kotlinx.collections.immutable.ImmutableList

/**
 * 音色切换：引擎 → 音色，并在顶部提供全量搜索。
 *
 * - 第一级仍是引擎列表；进入引擎后提供「按平台 / 按角色」双分组：
 *   按平台时以 bdetts / bdotts / 小米语音 / 讯飞配音 / Google Gemini 等平台为分组头，
 *   按角色时以 男性青年 / 女性青年 / 男童 等声音池为分组头；两者都带分组数量和横滑筛选。
 * - 每一条音色的副行统一显示「引擎名 · 声音池」，不再只依赖平台分组头才能看出引擎。
 * - 顶部搜索框直接检索全部音色（音色名、平台名、平台键、引擎名、声音池、speakerId），
 *   输入后不必先选引擎；点结果即选中并关闭。
 */
@Composable
fun ReadAloudVoiceSheet(
    show: Boolean,
    voices: ImmutableList<ReadAloudVoiceItemUi>,
    onDismissRequest: () -> Unit,
    onSelectVoice: (String) -> Unit,
) {
    // 每次都回到引擎列表：二级状态属于一次打开期间的临时导航。
    var selectedEngineKey by remember { mutableStateOf<VoiceEngineKey?>(null) }
    var groupMode by remember { mutableStateOf(VoiceGroupMode.Platform) }
    var selectedPoolName by remember { mutableStateOf<String?>(null) }
    var selectedPlatformKey by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    // 预测返回手势的进度：和首页模块管理一样，手指拖动时整页轻微缩小、变淡。
    var backProgress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(show) {
        if (show) {
            selectedEngineKey = null
            groupMode = VoiceGroupMode.Platform
            selectedPoolName = null
            selectedPlatformKey = null
            searchQuery = ""
            backProgress = 0f
        }
    }
    val engineGroups = remember(voices) {
        voices.groupBy { VoiceEngineKey(it.engineType, it.engineId) }
            .map { (key, items) -> VoiceEngineGroup(key, items.first().engineName, items) }
    }
    val searchResults = remember(voices, searchQuery) {
        if (searchQuery.isBlank()) {
            emptyList()
        } else {
            voices.filter { voice ->
                val family = VoicePlatformResolver.familyOf(voice.platformKey, voice.platformName)
                VoicePlatformResolver.matchesQuery(
                    searchQuery,
                    voice.name,
                    voice.engineName,
                    voice.platformName,
                    voice.platformKey,
                    family.label,
                    family.key,
                    voice.poolName,
                    voice.speakerId,
                )
            }
        }
    }
    val selectedGroup = selectedEngineKey?.let { key -> engineGroups.firstOrNull { it.key == key } }
    val searching = searchQuery.isNotBlank()
    val onVoiceSelected: (String) -> Unit = { voiceId ->
        onSelectVoice(voiceId)
        onDismissRequest()
    }
    val clearNavigation: () -> Unit = {
        selectedEngineKey = null
        groupMode = VoiceGroupMode.Platform
        selectedPoolName = null
        selectedPlatformKey = null
    }
    AppModalBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = if (selectedGroup == null && !searching) {
            stringResource(R.string.cloud_tts_select_engine)
        } else {
            stringResource(R.string.cloud_tts_select_voice)
        },
        startAction = selectedGroup?.takeIf { !searching }?.let {
            {
                MediumTonalButton(
                    onClick = clearNavigation,
                    icon = AppIcons.Back,
                    contentDescription = stringResource(R.string.back),
                )
            }
        },
    ) {
        // 二级页接管返回：先回到引擎列表，不关闭整个 sheet。与首页模块管理一致，
        // 手势进度实时驱动缩放/淡出，松手后才真正回退。
        PredictiveBackHandler(
            enabled = show && selectedGroup != null && !searching,
        ) { progress ->
            try {
                progress.collect { event -> backProgress = event.progress }
                clearNavigation()
            } finally {
                backProgress = 0f
            }
        }
        if (voices.isEmpty()) {
            EmptyVoicesHint()
        } else {
            SearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = stringResource(R.string.cloud_tts_search_voice_platform),
                autoFocus = false,
                onClear = { searchQuery = "" },
                clearDescription = stringResource(R.string.clear),
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            if (searching) {
                SearchVoiceList(
                    voices = searchResults,
                    onSelectVoice = onVoiceSelected,
                    onClearSearch = { searchQuery = "" },
                    modifier = Modifier.weight(1f, fill = false),
                )
            } else {
                // 引擎 → 音色 是页内下钻：进入时新页从右侧推入，返回时反向，和导航栈方向一致。
                AnimatedContent(
                    targetState = selectedGroup,
                    transitionSpec = {
                        if (targetState != null) {
                            (slideInHorizontally { it } + fadeIn()) togetherWith
                                    (slideOutHorizontally { -it / 3 } + fadeOut())
                        } else {
                            (slideInHorizontally { -it / 3 } + fadeIn()) togetherWith
                                    (slideOutHorizontally { it } + fadeOut())
                        }
                    },
                    // 只有「引擎 → 音色」这一层变化才播过渡；音色内容刷新不重放动画。
                    contentKey = { group -> group?.key?.listKey },
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .graphicsLayer {
                            val scale = 1f - backProgress * 0.08f
                            scaleX = scale
                            scaleY = scale
                            alpha = 1f - backProgress * 0.1f
                        },
                    label = "ReadAloudVoiceSheetPage",
                ) { group ->
                    if (group == null) {
                        EngineList(
                            groups = engineGroups,
                            onSelectEngine = { key ->
                                groupMode = VoiceGroupMode.Platform
                                selectedPoolName = null
                                selectedPlatformKey = null
                                selectedEngineKey = key
                            },
                        )
                    } else {
                        VoiceGroupPage(
                            voices = group.voices,
                            groupMode = groupMode,
                            onGroupModeChange = { mode ->
                                groupMode = mode
                                // 切换分组维度时清掉上一种维度的筛选，避免出现跨维度空列表。
                                selectedPoolName = null
                                selectedPlatformKey = null
                            },
                            selectedPoolName = selectedPoolName,
                            onPoolSelected = { pool -> selectedPoolName = pool },
                            selectedPlatformKey = selectedPlatformKey,
                            onPlatformSelected = { key -> selectedPlatformKey = key },
                            onSelectVoice = onVoiceSelected,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun EmptyVoicesHint() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        AppText(
            text = stringResource(R.string.cloud_tts_no_saved_voices),
            style = LegadoTheme.typography.bodyMedium,
            color = LegadoTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NoMatchHint(onClear: (() -> Unit)? = null) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppText(
            text = stringResource(R.string.cast_no_match),
            style = LegadoTheme.typography.bodyMedium,
            color = LegadoTheme.colorScheme.onSurfaceVariant,
        )
        if (onClear != null) {
            MediumTonalButton(
                onClick = onClear,
                text = stringResource(R.string.cloud_tts_clear_filter),
            )
        }
    }
}

@Composable
private fun EngineList(
    groups: List<VoiceEngineGroup>,
    onSelectEngine: (VoiceEngineKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(groups, key = { it.key.listKey }) { group ->
            val selectedVoice = group.selectedVoice
            TinyClickableSettingItem(
                title = group.name,
                description = when {
                    selectedVoice == null -> null
                    // 引擎级条目的名字就是引擎名，再显示一遍只会重复标题。
                    selectedVoice.isEngineDefault ->
                        stringResource(R.string.cloud_tts_default_voice)

                    else -> selectedVoice.name
                },
                imageVector = Icons.Default.RecordVoiceOver,
                color = if (selectedVoice != null) {
                    LegadoTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                } else {
                    LegadoTheme.colorScheme.surfaceContainerLow
                },
                onClick = { onSelectEngine(group.key) },
            )
        }
    }
}

@Composable
private fun VoiceGroupPage(
    voices: List<ReadAloudVoiceItemUi>,
    groupMode: VoiceGroupMode,
    onGroupModeChange: (VoiceGroupMode) -> Unit,
    selectedPoolName: String?,
    onPoolSelected: (String?) -> Unit,
    selectedPlatformKey: String?,
    onPlatformSelected: (String?) -> Unit,
    onSelectVoice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val poolNames = remember(voices) {
        voices.asSequence()
            .mapNotNull { it.poolName.trim().takeIf(String::isNotEmpty) }
            .distinct()
            .sortedWith(compareBy({ poolOrder(it) }, { it }))
            .toList()
    }
    val platformOptions = remember(voices) {
        voices.asSequence()
            .map { voice ->
                val family = VoicePlatformResolver.familyOf(voice.platformKey, voice.platformName)
                VoicePlatformKey(key = family.key, label = family.label)
            }
            .distinctBy { it.key }
            .sortedWith(compareBy({ platformOrder(it.key) }, { it.label }))
            .toList()
    }
    // 选中项在数据刷新后不存在时自动回到「全部」，避免筛选后列表变空且无法看出原因。
    val activePool = selectedPoolName?.takeIf { it in poolNames }
    val activePlatform = selectedPlatformKey?.takeIf { key -> platformOptions.any { it.key == key } }
    val filteredVoices = voices.filter { voice ->
        val voicePool = voice.poolName.trim()
        val voicePlatform = VoicePlatformResolver.familyOf(voice.platformKey, voice.platformName).key
        (activePool == null || voicePool == activePool) &&
                (activePlatform == null || voicePlatform == activePlatform)
    }
    // 声音池/平台筛选行和音色列表共用 420dp 高度上限，避免小屏机型上筛选行把列表顶出面板。
    Column(modifier = modifier.fillMaxWidth().heightIn(max = 420.dp)) {
        GroupFilterRow(
            groupMode = groupMode,
            onGroupModeChange = onGroupModeChange,
            poolNames = poolNames,
            selectedPoolName = activePool,
            onPoolSelected = onPoolSelected,
            platformOptions = platformOptions,
            selectedPlatformKey = activePlatform,
            onPlatformSelected = onPlatformSelected,
        )
        val hasFilter = activePool != null || activePlatform != null
        if (filteredVoices.isEmpty() && hasFilter) {
            NoMatchHint(
                onClear = {
                    onPoolSelected(null)
                    onPlatformSelected(null)
                },
            )
        } else {
            VoiceList(
                voices = filteredVoices,
                groupMode = groupMode,
                onSelectVoice = onSelectVoice,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

@Composable
private fun GroupFilterRow(
    groupMode: VoiceGroupMode,
    onGroupModeChange: (VoiceGroupMode) -> Unit,
    poolNames: List<String>,
    selectedPoolName: String?,
    onPoolSelected: (String?) -> Unit,
    platformOptions: List<VoicePlatformKey>,
    selectedPlatformKey: String?,
    onPlatformSelected: (String?) -> Unit,
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "mode:platform") {
            ToggleChip(
                label = stringResource(R.string.cloud_tts_group_by_platform),
                selected = groupMode == VoiceGroupMode.Platform,
                onToggle = { onGroupModeChange(VoiceGroupMode.Platform) },
            )
        }
        item(key = "mode:role") {
            ToggleChip(
                label = stringResource(R.string.cloud_tts_group_by_role),
                selected = groupMode == VoiceGroupMode.Role,
                onToggle = { onGroupModeChange(VoiceGroupMode.Role) },
            )
        }
        if (groupMode == VoiceGroupMode.Platform) {
            if (poolNames.isNotEmpty()) {
                item(key = "pool:all") {
                    ToggleChip(
                        label = stringResource(R.string.all),
                        selected = selectedPoolName == null,
                        onToggle = { onPoolSelected(null) },
                    )
                }
                items(poolNames, key = { "pool:$it" }) { poolName ->
                    ToggleChip(
                        label = poolName,
                        selected = selectedPoolName == poolName,
                        onToggle = { onPoolSelected(poolName) },
                    )
                }
            }
        } else {
            if (platformOptions.isNotEmpty()) {
                item(key = "platform:all") {
                    ToggleChip(
                        label = stringResource(R.string.all),
                        selected = selectedPlatformKey == null,
                        onToggle = { onPlatformSelected(null) },
                    )
                }
                items(platformOptions, key = { "platform:${it.key}" }) { platform ->
                    ToggleChip(
                        label = platform.label,
                        selected = selectedPlatformKey == platform.key,
                        onToggle = { onPlatformSelected(platform.key) },
                    )
                }
            }
        }
    }
}

private enum class VoiceGroupMode {
    Platform,
    Role,
}

/** 朗读候选里的声音池顺序：主角/儿童/少年/青年/中年/老年，其次自定义池按名称。 */
private fun poolOrder(name: String): Int = when {
    name.contains("主角") -> 0
    name.contains("童") -> 1
    name.contains("少年") -> 2
    name.contains("青年") -> 3
    name.contains("中年") -> 4
    name.contains("老年") -> 5
    else -> 6
}

/** 平台分组顺序：MultiTTS 自带离线引擎在前，在线/云端与未知平台在后，组内按名称。 */
private fun platformOrder(key: String): Int {
    val k = key.lowercase()
    return when {
        k == "family:baidu" || k.startsWith("bdetts") || k.startsWith("bdotts") -> 0
        k == "family:xiaomi" || k.startsWith("xiaomi") || k == "xinghe" -> 2
        k == "family:xfpeiyin" || k.startsWith("xfpeiyin") -> 3
        k == "family:bytedance" || k.startsWith("volc") || k == "huoshan" -> 4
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

@Composable
private fun GroupedVoiceList(
    groups: List<VoiceSection>,
    onSelectVoice: (String) -> Unit,
    showHeaders: Boolean = true,
    showPlatformInSubtitle: Boolean = true,
    collapsible: Boolean = false,
    initialCollapsedKeys: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
) {
    val sectionKeys = remember(groups) { groups.map { it.key } }
    // 折叠状态按当前分组集合重置：切换「按平台 / 按角色」或筛选后，默认展开当前选中音色所在组
    // （无选中时展开第一组），其余组收起；用户手动点开/收起后在本次面板打开期间保持。
    // 不把 sectionKeys 当 remember 的 key：搜索/筛选导致分组集合变化时不再重置用户手动折叠状态。
    // 仅在分组集合真的变化时把新出现的分组默认收起，并丢弃已消失分组的记录。
    var knownSectionKeys by remember { mutableStateOf(sectionKeys.toSet()) }
    var collapsedKeys by remember {
        mutableStateOf(
            if (collapsible) initialCollapsedKeys.filterTo(HashSet()) { it in sectionKeys } else emptySet(),
        )
    }
    LaunchedEffect(sectionKeys, collapsible) {
        val currentKeys = sectionKeys.toSet()
        if (!collapsible) {
            collapsedKeys = emptySet()
        } else {
            val added = currentKeys.filter { it !in knownSectionKeys }
            collapsedKeys = (collapsedKeys intersect currentKeys) + added
        }
        knownSectionKeys = currentKeys
    }
    val allCollapsed = collapsible && sectionKeys.isNotEmpty() && sectionKeys.all { it in collapsedKeys }
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (collapsible && showHeaders && groups.size > 1) {
            item(key = "collapse-all") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    MediumTonalButton(
                        onClick = {
                            collapsedKeys = if (allCollapsed) emptySet() else sectionKeys.toSet()
                        },
                        text = stringResource(
                            if (allCollapsed) R.string.cloud_tts_expand_all else R.string.cloud_tts_collapse_all,
                        ),
                    )
                }
            }
        }
        groups.forEach { section ->
            if (showHeaders) {
                val expanded = !collapsible || section.key !in collapsedKeys
                item(key = "section:${section.key}") {
                    PlatformHeader(
                        label = section.label,
                        count = section.voices.size,
                        expanded = expanded,
                        onToggle = if (collapsible) {
                            {
                                collapsedKeys = if (section.key in collapsedKeys) {
                                    collapsedKeys - section.key
                                } else {
                                    collapsedKeys + section.key
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
            }
            if (!collapsible || section.key !in collapsedKeys) {
                items(section.voices, key = { it.id }) { voice ->
                    VoiceRow(
                        voice = voice,
                        showPlatformInSubtitle = showPlatformInSubtitle,
                        onClick = { onSelectVoice(voice.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceList(
    voices: List<ReadAloudVoiceItemUi>,
    groupMode: VoiceGroupMode,
    onSelectVoice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sections = remember(voices, groupMode) {
        when (groupMode) {
            VoiceGroupMode.Platform -> voices
                .groupBy { voice ->
                    val family = VoicePlatformResolver.familyOf(voice.platformKey, voice.platformName)
                    VoicePlatformKey(key = family.key, label = family.label)
                }
                .map { (key, items) ->
                    VoiceSection(
                        key = key.key,
                        label = key.label,
                        voices = items.sortedWith(
                            compareBy({ poolOrder(it.poolName) }, { it.name.lowercase() }),
                        ),
                    )
                }
                .sortedWith(compareBy({ platformOrder(it.key) }, { it.label }))

            VoiceGroupMode.Role -> voices
                .groupBy { voice -> voice.poolName.trim().ifEmpty { "其他" } }
                .map { (pool, items) ->
                    VoiceSection(
                        key = "pool:$pool",
                        label = pool,
                        voices = items.sortedWith(
                            compareBy(
                                { platformOrder(it.platformKey.ifBlank { it.engineName }) },
                                { it.name.lowercase() },
                            ),
                        ),
                    )
                }
                .sortedWith(compareBy({ poolOrder(if (it.label == "其他") "" else it.label) }, { it.label }))
        }
    }
    val engineName = voices.firstOrNull()?.engineName.orEmpty()
    // 只有存在多个分组，或平台名与引擎名不同（如 MultiTTS 下的 bdetts/Google Gemini）时才画分组头；
    // 普通单引擎列表保持原来的扁平外观。
    val showHeaders = sections.size > 1 ||
        sections.firstOrNull()?.label?.let { it.isNotBlank() && it != engineName } == true
    // 默认展开选中音色所在的平台（没有选中时展开第一组），其余分组先收起，避免一屏全是
    // 同一平台的几十条音色；点分组头可单独展开/收起，右上角可一键全部展开/收起。
    val selectedSectionKey = sections.firstOrNull { section ->
        section.voices.any { it.isSelected }
    }?.key ?: sections.firstOrNull()?.key
    val initialCollapsed = sections.asSequence()
        .map { it.key }
        .filter { it != selectedSectionKey }
        .toSet()
    GroupedVoiceList(
        groups = sections,
        onSelectVoice = onSelectVoice,
        showHeaders = showHeaders,
        collapsible = showHeaders,
        initialCollapsedKeys = initialCollapsed,
        modifier = modifier,
    )
}

@Composable
private fun SearchVoiceList(
    voices: List<ReadAloudVoiceItemUi>,
    onSelectVoice: (String) -> Unit,
    onClearSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (voices.isEmpty()) {
        NoMatchHint(onClear = onClearSearch)
        return
    }
    val groups = remember(voices) {
        voices.groupBy { voice ->
            val family = VoicePlatformResolver.familyOf(
                voice.platformKey,
                voice.platformName.ifBlank { voice.engineName },
            )
            VoicePlatformKey(key = family.key, label = family.label)
        }.map { (key, items) ->
            VoiceSection(
                key = key.key,
                label = key.label,
                voices = items,
            )
        }.sortedWith(compareBy({ platformOrder(it.key) }, { it.label }))
    }
    GroupedVoiceList(
        groups = groups,
        onSelectVoice = onSelectVoice,
        collapsible = true,
        modifier = modifier,
    )
}

@Composable
private fun PlatformHeader(
    label: String,
    count: Int,
    expanded: Boolean = true,
    onToggle: (() -> Unit)? = null,
) {
    val headerContent: @Composable RowScope.() -> Unit = {
        AppText(
            text = "$label · $count",
            style = LegadoTheme.typography.labelMediumEmphasized,
            color = LegadoTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        if (onToggle != null) {
            AppIcon(
                imageVector = AppIcons.ExpandMore,
                contentDescription = stringResource(
                    if (expanded) R.string.a11y_expanded else R.string.a11y_collapsed,
                ),
                tint = LegadoTheme.colorScheme.primary,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = if (expanded) 0f else -90f },
            )
        }
    }
    if (onToggle != null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            headerContent()
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            headerContent()
        }
    }
}

@Composable
private fun VoiceRow(
    voice: ReadAloudVoiceItemUi,
    onClick: () -> Unit,
    showPlatformInSubtitle: Boolean = false,
) {
    val subtitle = when {
        voice.isEngineDefault -> stringResource(R.string.cloud_tts_default_voice)
        showPlatformInSubtitle -> voiceSubtitle(voice)
        else -> null
    }
    TinyClickableSettingItem(
        title = voice.name,
        description = subtitle,
        imageVector = Icons.Default.RecordVoiceOver,
        color = if (voice.isSelected) {
            LegadoTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        } else {
            LegadoTheme.colorScheme.surfaceContainerLow
        },
        trailingContent = {
            if (voice.isSelected) {
                AppIcon(
                    imageVector = Icons.Default.Check,
                    contentDescription = stringResource(R.string.cloud_tts_selected),
                    tint = LegadoTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        onClick = onClick,
    )
}

/**
 * 副行统一为「具体引擎/平台名 · 声音池」：优先用平台显示名（MultiTTS 下是 bdetts / 小米语音 /
 * 讯飞配音 / Google Gemini 等，在线引擎是 Gemini / 火山 / 字节等具体名字，不写成泛化的「云端」），
 * 没有平台信息时才回退到引擎名；已包含在音色名里的词不重复。
 */
private fun voiceSubtitle(voice: ReadAloudVoiceItemUi): String? {
    val engineToken = voice.platformName.ifBlank { voice.engineName }
    val tokens = buildList {
        if (engineToken.isNotBlank()) add(engineToken)
        if (voice.poolName.isNotBlank()) add(voice.poolName)
    }
    return tokens
        .distinct()
        .filterNot { token ->
            token.isBlank() || voice.name.contains(token, ignoreCase = true)
        }
        .joinToString(" · ")
        .ifBlank { null }
}

private data class VoiceEngineKey(
    val engineType: String,
    val engineId: String,
) {
    /** LazyColumn 的 key 需要稳定且可比较，直接用字符串避免依赖 data class 的 equals。 */
    val listKey: String = "$engineType\u0000$engineId"
}

private data class VoiceEngineGroup(
    val key: VoiceEngineKey,
    val name: String,
    val voices: List<ReadAloudVoiceItemUi>,
) {
    val selectedVoice: ReadAloudVoiceItemUi? get() = voices.firstOrNull { it.isSelected }
}

private data class VoicePlatformKey(
    val key: String,
    val label: String,
)

private data class VoiceSection(
    val key: String,
    val label: String,
    val voices: List<ReadAloudVoiceItemUi>,
)
