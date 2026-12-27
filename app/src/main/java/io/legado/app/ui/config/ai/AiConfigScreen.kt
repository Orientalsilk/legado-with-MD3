package io.legado.app.ui.config.ai

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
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
import io.legado.app.feature.settings.search.SearchableSetting
import io.legado.app.feature.settings.search.SearchableSettingsList
import io.legado.app.ui.theme.AppDimens
import io.legado.app.ui.theme.AppShapes
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.AppScaffold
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
            text = stringResource(R.string.ai_platform_delete_confirm, target.providerName, target.modelName),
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
                    onEdit = { platform -> onNavigateToProviderEdit(platform.providerId) },
                    onDelete = { platform -> pendingDeletePlatform = platform },
                    onAdd = { onNavigateToProviderEdit(null) }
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
}

@Composable
private fun PlatformRotationSection(
    state: AiConfigUiState,
    onToggle: (String, Boolean) -> Unit,
    onMove: (String, Int) -> Unit,
    onTest: (String) -> Unit,
    onTestAll: () -> Unit,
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
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .padding(horizontal = AppDimens.PageHorizontal)
                .fillMaxWidth()
                .clip(RoundedCornerShape(AppShapes.Card))
                .background(colors.surfaceContainerLow)
        ) {
            if (state.platforms.isEmpty()) {
                AppText(
                    text = stringResource(R.string.ai_platform_empty),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    style = LegadoTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = colors.outlineVariant.copy(alpha = 0.45f)
                )
            } else {
                state.platforms.forEachIndexed { index, platform ->
                    PlatformRow(
                        platform = platform,
                        canMoveUp = index > 0,
                        canMoveDown = index < state.platforms.lastIndex,
                        isTestingAll = state.isTestingAll,
                        onToggle = { onToggle(platform.modelProfileId, it) },
                        onMoveUp = { onMove(platform.modelProfileId, -1) },
                        onMoveDown = { onMove(platform.modelProfileId, 1) },
                        onTest = { onTest(platform.modelProfileId) },
                        onEdit = { onEdit(platform) },
                        onDelete = { onDelete(platform) }
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = colors.outlineVariant.copy(alpha = 0.45f)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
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
        if (state.platforms.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.padding(horizontal = AppDimens.PageHorizontal)) {
                SmallTonalButton(
                    onClick = onTestAll,
                    enabled = !state.isTestingAll && state.platforms.any { it.enabled },
                    icon = Icons.Default.Refresh,
                    text = stringResource(
                        if (state.isTestingAll) R.string.ai_platform_testing_all else R.string.ai_platform_test_all
                    )
                )
            }
        }
    }
}

@Composable
private fun PlatformRow(
    platform: AiPlatformListItemUi,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    isTestingAll: Boolean,
    onToggle: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LegadoTheme.colorScheme
    val statusLabel = when (platform.testState) {
        AiPlatformTestState.Untested -> stringResource(R.string.ai_platform_status_untested)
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
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppText(
                        text = platform.providerName,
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
                Spacer(Modifier.height(2.dp))
                AppText(
                    text = platform.modelName + " · " + platform.modelId,
                    style = LegadoTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                AppText(
                    text = platform.baseUrl,
                    style = LegadoTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                AppText(
                    text = platform.maskedKey,
                    style = LegadoTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                AppText(
                    text = statusLabel,
                    style = LegadoTheme.typography.labelSmall,
                    color = statusColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowUp,
                    contentDescription = stringResource(R.string.ai_platform_move_up)
                )
            }
            IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.ai_platform_move_down)
                )
            }
            IconButton(
                onClick = onTest,
                enabled = !isTestingAll && platform.testState != AiPlatformTestState.Testing
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.ai_platform_test_one),
                    tint = colors.primary
                )
            }
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = stringResource(R.string.edit)
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.delete),
                    tint = colors.error
                )
            }
        }
    }
}
