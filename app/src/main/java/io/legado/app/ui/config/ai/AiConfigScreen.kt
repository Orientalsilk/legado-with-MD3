package io.legado.app.ui.config.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.domain.model.AiProviderPreset
import io.legado.app.domain.model.AiProviderPresets
import io.legado.app.feature.settings.search.SearchableSetting
import io.legado.app.feature.settings.search.SearchableSettingsList
import io.legado.app.ui.theme.AppDimens
import io.legado.app.ui.theme.AppShapes
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.button.series.SmallTonalButton
import io.legado.app.ui.widget.components.card.TextCard
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.title.AdaptiveTitle
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import io.legado.app.ui.widget.components.topbar.TopBarNavigationButton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import org.koin.androidx.compose.koinViewModel

@Composable
fun AiConfigRouteScreen(
    onBackClick: () -> Unit,
    onNavigateToProviderEdit: (providerId: String?) -> Unit,
    onNavigateToModelEdit: (providerId: String?, modelProfileId: String?) -> Unit,
    onNavigateToTranslation: () -> Unit,
    onNavigateToAiSummary: () -> Unit,
    onNavigateToAiPrompt: () -> Unit,
    viewModel: AiConfigViewModel = koinViewModel()
) {
    AiConfigScreen(
        state = viewModel.uiState.collectAsStateWithLifecycle().value,
        effects = viewModel.effects,
        onIntent = viewModel::onIntent,
        onBackClick = onBackClick,
        onNavigateToProviderEdit = onNavigateToProviderEdit,
        onNavigateToModelEdit = onNavigateToModelEdit,
        onNavigateToTranslation = onNavigateToTranslation,
        onNavigateToAiSummary = onNavigateToAiSummary,
        onNavigateToAiPrompt = onNavigateToAiPrompt
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiConfigScreen(
    state: AiConfigUiState,
    effects: Flow<AiConfigEffect>,
    onIntent: (AiConfigIntent) -> Unit,
    onBackClick: () -> Unit,
    onNavigateToProviderEdit: (providerId: String?) -> Unit,
    onNavigateToModelEdit: (providerId: String?, modelProfileId: String?) -> Unit,
    onNavigateToTranslation: () -> Unit,
    onNavigateToAiSummary: () -> Unit,
    onNavigateToAiPrompt: () -> Unit
) {
    val scrollBehavior = GlassTopAppBarDefaults.defaultScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    var showModelSheet by remember { mutableStateOf(false) }
    var showAddPlatformSheet by remember { mutableStateOf(false) }
    var presetKeyTarget by remember { mutableStateOf<AiProviderPreset?>(null) }
    var presetApiKey by remember { mutableStateOf("") }
    var pickerProviderId by remember { mutableStateOf<String?>(null) }
    var pendingDeletePlatform by remember { mutableStateOf<AiPlatformListItemUi?>(null) }

    LaunchedEffect(Unit) {
        effects.collectLatest { effect ->
            when (effect) {
                is AiConfigEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
            }
        }
    }

    pendingDeletePlatform?.let { target ->
        AppAlertDialog(
            show = true,
            onDismissRequest = { pendingDeletePlatform = null },
            title = stringResource(R.string.ai_platform_delete_title),
            text = stringResource(R.string.ai_platform_delete_confirm, target.providerName),
            confirmText = stringResource(R.string.delete),
            onConfirm = {
                onIntent(AiConfigIntent.DeletePlatform(target.modelProfileId))
                pendingDeletePlatform = null
            },
            dismissText = stringResource(R.string.cancel),
            onDismiss = { pendingDeletePlatform = null }
        )
    }

    AppScaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            GlassMediumFlexibleTopAppBar(
                title = stringResource(R.string.ai_config),
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    TopBarNavigationButton(onClick = onBackClick)
                }
            )
        }
    ) { paddingValues ->
        SearchableSettingsList(
            contentPadding = adaptiveContentPadding(
                top = paddingValues.calculateTopPadding(),
                bottom = 120.dp
            )
        ) {
            item {
                PlatformRotationSection(
                    state = state,
                    onToggle = { id, enabled -> onIntent(AiConfigIntent.TogglePlatform(id, enabled)) },
                    onMove = { id, delta -> onIntent(AiConfigIntent.MovePlatform(id, delta)) },
                    onTest = { id -> onIntent(AiConfigIntent.TestPlatform(id)) },
                    onTestAll = { onIntent(AiConfigIntent.TestAllPlatforms) },
                    onChangeModel = { platform -> pickerProviderId = platform.providerId },
                    onEdit = { platform -> onNavigateToProviderEdit(platform.providerId) },
                    onDelete = { platform -> pendingDeletePlatform = platform },
                    onAdd = { showAddPlatformSheet = true }
                )
            }

            item {
                SplicedColumnGroup(title = stringResource(R.string.ai_provider_database)) {
                    state.providers.forEach { provider ->
                        ClickableSettingItem(
                            title = provider.providerName,
                            description = provider.baseUrl,
                            option = "${provider.protocol} / ${provider.modelCount}",
                            onClick = { onNavigateToProviderEdit(provider.providerId) }
                        )
                    }
                    SearchableSetting("ai.ai_new_provider") {
                        ClickableSettingItem(
                            title = stringResource(R.string.ai_new_provider),
                            onClick = { onNavigateToProviderEdit(null) }
                        )
                    }
                }
            }

            item {
                SplicedColumnGroup(title = stringResource(R.string.ai_model_database)) {
                    SearchableSetting("ai.ai_current_model") {
                        ClickableSettingItem(
                            title = stringResource(R.string.ai_current_model),
                            description = state.currentModelName.ifBlank { stringResource(R.string.ai_model_not_configured) },
                            onClick = {
                                if (state.models.none { it.text && it.enabled }) {
                                    onNavigateToProviderEdit(null)
                                } else {
                                    showModelSheet = true
                                }
                            }
                        )
                    }
                }
            }

            item {
                SplicedColumnGroup(title = stringResource(R.string.ai_tasks)) {
                    SearchableSetting("ai.translation_config") {
                        ClickableSettingItem(
                            title = stringResource(R.string.translation_config),
                            onClick = onNavigateToTranslation
                        )
                    }
                    SearchableSetting("ai.ai_chapter_summary") {
                        ClickableSettingItem(
                            title = stringResource(R.string.ai_chapter_summary),
                            onClick = onNavigateToAiSummary
                        )
                    }
                    SearchableSetting("ai.ai_prompt_config") {
                        ClickableSettingItem(
                            title = stringResource(R.string.ai_prompt_config),
                            description = stringResource(R.string.ai_prompt_config_desc),
                            onClick = onNavigateToAiPrompt
                        )
                    }
                }
            }

            item {
                SplicedColumnGroup(title = stringResource(R.string.ai_skills)) {
                    ClickableSettingItem(
                        title = stringResource(R.string.ai_new_skill),
                        onClick = {}
                    )
                }
            }
        }
    }

    AppModalBottomSheet(
        show = showModelSheet,
        onDismissRequest = { showModelSheet = false },
        title = stringResource(R.string.ai_select_model)
    ) {
        LazyColumn {
            state.providers.filter { it.models.any { model -> model.text && model.enabled } }.forEach { provider ->
                item {
                    SplicedColumnGroup(title = provider.providerName) {
                        if (provider.models.isEmpty()) {
                            ClickableSettingItem(
                                title = stringResource(R.string.ai_no_models_imported),
                                description = stringResource(R.string.ai_fetch_and_save_models),
                                onClick = {
                                    showModelSheet = false
                                    onNavigateToProviderEdit(provider.providerId)
                                }
                            )
                        } else {
                            provider.models.filter { it.text && it.enabled }.forEach { model ->
                                ClickableSettingItem(
                                    title = model.modelName,
                                    description = model.modelId,
                                    trailingContent = if (model.isCurrent) {
                                        { TextCard(text = stringResource(R.string.ai_current)) }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        onIntent(AiConfigIntent.SetDefaultModel(model.modelProfileId))
                                        showModelSheet = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    AppModalBottomSheet(
        show = showAddPlatformSheet,
        onDismissRequest = { showAddPlatformSheet = false },
        title = stringResource(R.string.ai_add_platform_choose)
    ) {
        LazyColumn {
            item {
                SplicedColumnGroup(title = stringResource(R.string.ai_quick_platforms)) {
                    AiProviderPresets.items.filter { it.quickAdd }.forEach { preset ->
                        ClickableSettingItem(
                            title = preset.name,
                            description = "${preset.modelId} · ${preset.baseUrl}",
                            onClick = {
                                showAddPlatformSheet = false
                                presetApiKey = ""
                                presetKeyTarget = preset
                            }
                        )
                    }
                }
            }
            item {
                SplicedColumnGroup {
                    ClickableSettingItem(
                        title = stringResource(R.string.ai_custom_provider),
                        description = stringResource(R.string.ai_custom_provider_summary),
                        onClick = {
                            showAddPlatformSheet = false
                            onNavigateToProviderEdit(null)
                        }
                    )
                }
            }
        }
    }

    presetKeyTarget?.let { preset ->
        AppAlertDialog(
            show = true,
            onDismissRequest = { presetKeyTarget = null },
            title = stringResource(R.string.ai_quick_add_title, preset.name),
            content = {
                Column {
                    AppText(
                        text = stringResource(R.string.ai_quick_add_model_hint, preset.modelId),
                        style = LegadoTheme.typography.bodyMedium,
                        color = LegadoTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    AppTextField(
                        value = presetApiKey,
                        onValueChange = { presetApiKey = it },
                        modifier = Modifier.fillMaxWidth(),
                        backgroundColor = LegadoTheme.colorScheme.surface,
                        label = stringResource(R.string.ai_api_key),
                        minLines = 2,
                        maxLines = 4,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Password
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    AppText(
                        text = stringResource(R.string.ai_quick_add_key_hint),
                        style = LegadoTheme.typography.bodySmall,
                        color = LegadoTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmText = stringResource(R.string.ai_quick_add_confirm),
            confirmEnabled = presetApiKey.isNotBlank() && !state.isAddingPreset,
            onConfirm = {
                onIntent(AiConfigIntent.AddPresetPlatform(preset.id, presetApiKey))
                presetKeyTarget = null
            },
            dismissText = stringResource(R.string.cancel),
            onDismiss = { presetKeyTarget = null }
        )
    }

    val pickerPlatform = pickerProviderId?.let { id -> state.platforms.firstOrNull { it.providerId == id } }
    if (pickerPlatform != null) {
        AppModalBottomSheet(
            show = true,
            onDismissRequest = { pickerProviderId = null },
            title = stringResource(R.string.ai_platform_choose_model)
        ) {
            LazyColumn {
                item {
                    SplicedColumnGroup(title = pickerPlatform.providerName) {
                        pickerPlatform.models.forEach { model ->
                            ClickableSettingItem(
                                title = model.modelName,
                                description = model.modelId,
                                trailingContent = if (model.modelProfileId == pickerPlatform.modelProfileId) {
                                    { TextCard(text = stringResource(R.string.ai_current)) }
                                } else {
                                    null
                                },
                                onClick = {
                                    onIntent(
                                        AiConfigIntent.SelectPlatformModel(
                                            providerId = pickerPlatform.providerId,
                                            modelProfileId = model.modelProfileId
                                        )
                                    )
                                    pickerProviderId = null
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlatformRotationSection(
    state: AiConfigUiState,
    onToggle: (String, Boolean) -> Unit,
    onMove: (String, Int) -> Unit,
    onTest: (String) -> Unit,
    onTestAll: () -> Unit,
    onChangeModel: (AiPlatformListItemUi) -> Unit,
    onEdit: (AiPlatformListItemUi) -> Unit,
    onDelete: (AiPlatformListItemUi) -> Unit,
    onAdd: () -> Unit
) {
    val colors = LegadoTheme.colorScheme
    Column(modifier = Modifier.padding(top = AppDimens.GroupGap / 2, bottom = AppDimens.GroupGap / 2)) {
        AdaptiveTitle(
            text = stringResource(R.string.ai_platform_rotation),
            modifier = Modifier
                .padding(start = AppDimens.PageHorizontal, bottom = 4.dp)
                .semantics { heading() }
        )
        AppText(
            text = stringResource(R.string.ai_platform_rotation_summary),
            modifier = Modifier.padding(horizontal = AppDimens.PageHorizontal),
            style = LegadoTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )
        if (state.platforms.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            SmallTonalButton(
                onClick = onTestAll,
                modifier = Modifier
                    .padding(horizontal = AppDimens.PageHorizontal)
                    .fillMaxWidth(),
                enabled = !state.isTestingAll && state.platforms.any { it.enabled },
                icon = Icons.Default.Refresh,
                text = stringResource(
                    if (state.isTestingAll) R.string.ai_platform_testing_all else R.string.ai_platform_test_all
                ),
                containerColor = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer
            )
        }
        Spacer(Modifier.height(10.dp))
        if (state.platforms.isEmpty()) {
            Column(
                modifier = Modifier
                    .padding(horizontal = AppDimens.PageHorizontal)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AppShapes.Card))
                    .background(colors.surfaceContainerLow)
                    .padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                AppText(
                    text = stringResource(R.string.ai_platform_empty),
                    style = LegadoTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))
        } else {
            Column(
                modifier = Modifier.padding(horizontal = AppDimens.PageHorizontal),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                state.platforms.forEachIndexed { index, platform ->
                    PlatformCard(
                        index = index,
                        platform = platform,
                        canMoveUp = index > 0,
                        canMoveDown = index < state.platforms.lastIndex,
                        isTestingAll = state.isTestingAll,
                        onToggle = { onToggle(platform.providerId, it) },
                        onMoveUp = { onMove(platform.providerId, -1) },
                        onMoveDown = { onMove(platform.providerId, 1) },
                        onTest = { onTest(platform.providerId) },
                        onChangeModel = { onChangeModel(platform) },
                        onEdit = { onEdit(platform) },
                        onDelete = { onDelete(platform) }
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .padding(horizontal = AppDimens.PageHorizontal)
                .fillMaxWidth()
                .clip(RoundedCornerShape(AppShapes.Card))
                .background(colors.surfaceContainerLow)
                .clickable(onClick = onAdd)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                tint = colors.primary
            )
            Spacer(Modifier.width(12.dp))
            AppText(
                text = stringResource(R.string.ai_platform_add),
                style = LegadoTheme.typography.bodyLarge,
                color = colors.primary
            )
        }
    }
}

@Composable
private fun PlatformCard(
    index: Int,
    platform: AiPlatformListItemUi,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    isTestingAll: Boolean,
    onToggle: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onTest: () -> Unit,
    onChangeModel: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LegadoTheme.colorScheme
    val shape = RoundedCornerShape(AppShapes.Card)
    val keySummary = when {
        platform.keyCount <= 0 -> stringResource(R.string.ai_platform_no_key)
        platform.keyCount > 1 -> stringResource(R.string.ai_platform_key_count_rotating, platform.keyCount)
        else -> stringResource(R.string.ai_platform_key_count, platform.keyCount)
    }
    val statusLabel = when (platform.testState) {
        AiPlatformTestState.Untested -> null
        AiPlatformTestState.Testing -> stringResource(R.string.ai_platform_status_testing)
        AiPlatformTestState.Available -> stringResource(R.string.ai_platform_status_available)
        AiPlatformTestState.Failed -> stringResource(R.string.ai_platform_status_failed)
    }
    val statusColor = when (platform.testState) {
        AiPlatformTestState.Available -> colors.primary
        AiPlatformTestState.Failed -> colors.error
        else -> colors.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceContainerLow)
            .border(0.5.dp, colors.outlineVariant.copy(alpha = 0.4f), shape)
            .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppText(
                        text = "${index + 1}. ${platform.providerName}",
                        style = LegadoTheme.typography.titleMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (platform.isPrimary) {
                        Spacer(Modifier.width(6.dp))
                        TextCard(text = stringResource(R.string.ai_platform_primary))
                    }
                }
                Spacer(Modifier.height(4.dp))
                AppText(
                    text = stringResource(
                        R.string.ai_platform_model_summary,
                        platform.modelId,
                        keySummary
                    ),
                    style = LegadoTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (statusLabel != null) {
                    Spacer(Modifier.height(4.dp))
                    AppText(
                        text = statusLabel,
                        style = LegadoTheme.typography.labelSmall,
                        color = statusColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (platform.testMessage.isNotBlank() && platform.testState == AiPlatformTestState.Failed) {
                    AppText(
                        text = platform.testMessage,
                        style = LegadoTheme.typography.labelSmall,
                        color = colors.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = platform.enabled,
                onCheckedChange = onToggle
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallTonalButton(
                onClick = onMoveUp,
                enabled = canMoveUp,
                icon = Icons.Default.KeyboardArrowUp,
                contentDescription = stringResource(R.string.ai_platform_move_up)
            )
            SmallTonalButton(
                onClick = onMoveDown,
                enabled = canMoveDown,
                icon = Icons.Default.KeyboardArrowDown,
                contentDescription = stringResource(R.string.ai_platform_move_down)
            )
            SmallTonalButton(
                onClick = onTest,
                enabled = !isTestingAll && platform.testState != AiPlatformTestState.Testing,
                text = stringResource(R.string.test)
            )
            SmallTonalButton(
                onClick = onChangeModel,
                text = stringResource(R.string.ai_platform_change_model)
            )
            SmallTonalButton(
                onClick = onEdit,
                text = stringResource(R.string.edit)
            )
            SmallTonalButton(
                onClick = onDelete,
                text = stringResource(R.string.delete),
                contentColor = colors.error
            )
        }
    }
}
