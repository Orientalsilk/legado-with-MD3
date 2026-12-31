package io.legado.app.ui.book.readaloud

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
 * - 第一级仍是引擎列表；进入引擎后先按声音池（男性青年/女性青年等）筛选，再按平台归类
 *   （MultiTTS 下区分 bdetts / bdotts / 小米语音 / 讯飞配音 / Google Gemini 等），
 *   不再把几十个平台和音色混成一个扁平长列表。
 * - 顶部搜索框直接检索全部音色（音色名、平台名、平台键、引擎名、speakerId），输入后不必
 *   先选引擎；点结果即选中并关闭。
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
    var selectedPoolName by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    // 预测返回手势的进度：和首页模块管理一样，手指拖动时整页轻微缩小、变淡。
    var backProgress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(show) {
        if (show) {
            selectedEngineKey = null
            selectedPoolName = null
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
                VoicePlatformResolver.matchesQuery(
                    searchQuery,
                    voice.name,
                    voice.engineName,
                    voice.platformName,
                    voice.platformKey,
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
                    onClick = {
                        selectedEngineKey = null
                        selectedPoolName = null
                    },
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
                selectedEngineKey = null
                selectedPoolName = null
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
                                selectedPoolName = null
                                selectedEngineKey = key
                            },
                        )
                    } else {
                        VoiceGroupPage(
                            voices = group.voices,
                            selectedPoolName = selectedPoolName,
                            onPoolSelected = { pool -> selectedPoolName = pool },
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
private fun NoMatchHint() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        AppText(
            text = stringResource(R.string.cast_no_match),
            style = LegadoTheme.typography.bodyMedium,
            color = LegadoTheme.colorScheme.onSurfaceVariant,
        )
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
    selectedPoolName: String?,
    onPoolSelected: (String?) -> Unit,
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
    // 选中池在数据刷新后不存在时自动回到「全部」，避免筛选后列表变空且无法看出原因。
    val activePool = selectedPoolName?.takeIf { it in poolNames }
    // 声音池 chips 和音色列表共用 420dp 高度上限，避免小屏机型上筛选行把列表顶出面板。
    Column(modifier = modifier.fillMaxWidth().heightIn(max = 420.dp)) {
        if (poolNames.isNotEmpty()) {
            PoolFilterRow(
                poolNames = poolNames,
                selectedPoolName = activePool,
                onPoolSelected = onPoolSelected,
            )
        }
        VoiceList(
            voices = if (activePool == null) voices else voices.filter { it.poolName == activePool },
            onSelectVoice = onSelectVoice,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
private fun PoolFilterRow(
    poolNames: List<String>,
    selectedPoolName: String?,
    onPoolSelected: (String?) -> Unit,
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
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

@Composable
private fun VoiceList(
    voices: List<ReadAloudVoiceItemUi>,
    onSelectVoice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val groups = remember(voices) {
        voices.groupBy { voice ->
            VoicePlatformKey(
                key = voice.platformKey.ifBlank { "other" },
                label = voice.platformName.ifBlank { "其他音色" },
            )
        }.map { (key, items) -> VoicePlatformGroup(key, items) }
    }
    val engineName = voices.firstOrNull()?.engineName.orEmpty()
    // 只有存在多个平台，或平台名与引擎名不同（如 MultiTTS 下的 bdetts/Google Gemini）时才画分组头；
    // 普通单引擎列表保持原来的扁平外观。
    val showHeaders = groups.size > 1 ||
        groups.firstOrNull()?.key?.label?.let { it.isNotBlank() && it != engineName } == true
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        groups.forEach { group ->
            if (showHeaders) {
                item(key = "platform:${group.key.key}") {
                    PlatformHeader(label = group.key.label, count = group.voices.size)
                }
            }
            items(group.voices, key = { it.id }) { voice ->
                VoiceRow(
                    voice = voice,
                    onClick = { onSelectVoice(voice.id) },
                )
            }
        }
    }
}

@Composable
private fun SearchVoiceList(
    voices: List<ReadAloudVoiceItemUi>,
    onSelectVoice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (voices.isEmpty()) {
        NoMatchHint()
        return
    }
    val groups = remember(voices) {
        voices.groupBy { voice ->
            VoicePlatformKey(
                key = voice.platformKey.ifBlank { voice.engineName.ifBlank { "other" } },
                label = voice.platformName.ifBlank { voice.engineName.ifBlank { "其他音色" } },
            )
        }.map { (key, items) -> VoicePlatformGroup(key, items) }
    }
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        groups.forEach { group ->
            item(key = "search-platform:${group.key.key}") {
                PlatformHeader(label = group.key.label, count = group.voices.size)
            }
            items(group.voices, key = { it.id }) { voice ->
                VoiceRow(
                    voice = voice,
                    showPlatformInSubtitle = true,
                    onClick = { onSelectVoice(voice.id) },
                )
            }
        }
    }
}

@Composable
private fun PlatformHeader(label: String, count: Int) {
    AppText(
        text = "$label · $count",
        style = LegadoTheme.typography.labelMediumEmphasized,
        color = LegadoTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun VoiceRow(
    voice: ReadAloudVoiceItemUi,
    onClick: () -> Unit,
    showPlatformInSubtitle: Boolean = false,
) {
    val subtitle = when {
        voice.isEngineDefault -> stringResource(R.string.cloud_tts_default_voice)
        showPlatformInSubtitle -> listOf(voice.poolName, voice.platformName, voice.engineName)
            .filter { it.isNotBlank() }
            .distinct()
            .filterNot { voice.name.contains(it, ignoreCase = true) }
            .joinToString(" · ")
            .ifBlank { null }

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

private data class VoicePlatformGroup(
    val key: VoicePlatformKey,
    val voices: List<ReadAloudVoiceItemUi>,
)
