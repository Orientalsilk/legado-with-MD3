package io.legado.app.ui.config.themeConfig

import io.legado.app.feature.settings.search.SearchableSetting
import io.legado.app.feature.settings.search.SearchableSettingsList
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.domain.model.settings.NavigationAnimationStyle
import io.legado.app.domain.model.settings.TextAnimationLevel
import io.legado.app.domain.model.settings.ThemeSettings
import io.legado.app.domain.model.settings.isEyeProtectionConfigured
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.FontFolderState
import io.legado.app.ui.widget.components.FontSelectSheet
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.button.series.MediumTonalButton
import io.legado.app.ui.widget.components.dialog.TimePickerDialog
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.DropdownListSettingItem
import io.legado.app.ui.widget.components.settingItem.SliderSettingItem
import io.legado.app.ui.widget.components.settingItem.SwitchSettingItem
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import io.legado.app.ui.widget.components.topbar.TopBarNavigationButton

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ThemeConfigScreen(
    state: ThemeConfigUiState,
    onIntent: (ThemeConfigIntent) -> Unit,
    onBackClick: () -> Unit,
    onNavigateToCustomTheme: () -> Unit = {},
    onNavigateToThemeManage: () -> Unit = {},
) {
    val appShell = state.appShell
    val theme = state.theme
    val scrollBehavior = GlassTopAppBarDefaults.defaultScrollBehavior()
    val resources = LocalResources.current
    fun updateTheme(transform: (ThemeSettings) -> ThemeSettings) =
        onIntent(ThemeConfigIntent.UpdateTheme(transform))
    val fontFolderState = remember(state.fontFolder) {
        FontFolderState.Loaded(state.fontFolder.takeIf { it.isNotEmpty() }?.let(android.net.Uri::parse))
    }

    AppScaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            GlassMediumFlexibleTopAppBar(
                title = stringResource(R.string.theme_setting),
                scrollBehavior = scrollBehavior,
                navigationIcon = { TopBarNavigationButton(onClick = onBackClick) }
            )
        }
    ) { paddingValues ->
        SearchableSettingsList(
            modifier = Modifier.fillMaxSize(),
            contentPadding = adaptiveContentPadding(
                top = paddingValues.calculateTopPadding(),
                bottom = 120.dp
            )
        ) {
            item {
                Spacer(modifier = Modifier.height(8.dp))
                SplicedColumnGroup(title = stringResource(R.string.theme)) {
                    SearchableSetting("theme.theme_mode") {
                        ThemeModeSelector(
                            selectedMode = appShell.themeMode,
                            onModeSelected = { onIntent(ThemeConfigIntent.SetThemeMode(it)) }
                        )
                    }
                    SearchableSetting("theme.pure_black") {
                        SwitchSettingItem(
                            title = stringResource(R.string.pure_black),
                            checked = theme.isPureBlack,
                            onCheckedChange = { value -> updateTheme { it.copy(isPureBlack = value) } }
                        )
                    }
                    SearchableSetting("theme.font_setting") {
                        ClickableSettingItem(
                            title = stringResource(R.string.font_setting),
                            onClick = { onIntent(ThemeConfigIntent.ShowSheet(ThemeConfigSheet.Font)) }
                        )
                    }
                }

                SplicedColumnGroup {
                    SearchableSetting("theme.change_icon") {
                        ClickableSettingItem(
                            title = stringResource(R.string.change_icon),
                            description = stringResource(R.string.change_icon_summary),
                            onClick = { onIntent(ThemeConfigIntent.ShowSheet(ThemeConfigSheet.LauncherIcon)) }
                        )
                    }
                    SearchableSetting("theme.navigation_animation") {
                        val styles = NavigationAnimationStyle.entries
                        DropdownListSettingItem(
                            title = stringResource(R.string.navigation_animation),
                            selectedValue = appShell.navigationAnimationStyle.storedValue,
                            displayEntries = styles.map { style ->
                                when (style) {
                                    NavigationAnimationStyle.Default -> stringResource(R.string.text_default)
                                    NavigationAnimationStyle.Miuix -> "Miuix"
                                    NavigationAnimationStyle.Scale -> stringResource(R.string.navigation_animation_scale)
                                }
                            }.toTypedArray(),
                            entryValues = styles.map { it.storedValue }.toTypedArray(),
                            onValueChange = {
                                onIntent(ThemeConfigIntent.SetNavigationAnimationStyle(
                                    NavigationAnimationStyle.fromStoredValue(it)
                                ))
                            }
                        )
                    }
                    TextAnimationSettings(appShell.textAnimationLevel) { level ->
                        onIntent(ThemeConfigIntent.SetTextAnimationLevel(level))
                    }
                    SearchableSetting("theme.predictive_back") {
                        SwitchSettingItem(
                            title = stringResource(R.string.predictive_back),
                            description = stringResource(R.string.predictive_back_summary),
                            checked = appShell.predictiveBackEnabled,
                            onCheckedChange = { onIntent(ThemeConfigIntent.SetPredictiveBackEnabled(it)) }
                        )
                    }
                    SearchableSetting("theme.reader_shared_element") {
                        SwitchSettingItem(
                            title = stringResource(R.string.reader_shared_element),
                            description = stringResource(R.string.reader_shared_element_summary),
                            checked = appShell.readerSharedElementEnabled,
                            onCheckedChange = { onIntent(ThemeConfigIntent.SetReaderSharedElementEnabled(it)) }
                        )
                    }
                    SearchableSetting("theme.font_scale") {
                        SliderSettingItem(
                            title = stringResource(R.string.font_scale),
                            valueLabel = { resources.getString(R.string.font_scale_summary, it / 10f) },
                            value = appShell.fontScale.toFloat(),
                            defaultValue = 10f,
                            valueRange = 8f..16f,
                            steps = 7,
                            onValueChange = { value -> onIntent(ThemeConfigIntent.SetFontScale(value.toInt())) }
                        )
                    }
                }

                SplicedColumnGroup(title = stringResource(R.string.main_activity)) {
                    SearchableSetting("theme.main_navigation_settings") {
                        ClickableSettingItem(
                            title = stringResource(R.string.main_navigation_settings),
                            description = stringResource(R.string.main_navigation_settings_summary),
                            onClick = { onIntent(ThemeConfigIntent.ShowSheet(ThemeConfigSheet.MainNavigation)) },
                        )
                    }
                    SearchableSetting("theme.show_status") {
                        SwitchSettingItem(
                            title = stringResource(R.string.show_status),
                            checked = appShell.showStatusBar,
                            onCheckedChange = { onIntent(ThemeConfigIntent.SetShowStatusBar(it)) }
                        )
                    }
                    SearchableSetting("theme.show_swipe_animation") {
                        SwitchSettingItem(
                            title = stringResource(R.string.show_swipe_animation),
                            checked = appShell.swipeAnimation,
                            onCheckedChange = { onIntent(ThemeConfigIntent.SetSwipeAnimation(it)) }
                        )
                    }
                    SearchableSetting("theme.top_bottom_bar_settings") {
                        ClickableSettingItem(
                            title = stringResource(R.string.top_bottom_bar_settings),
                            description = stringResource(R.string.top_bottom_bar_settings_summary),
                            onClick = { onIntent(ThemeConfigIntent.ShowSheet(ThemeConfigSheet.TopBottomBar)) },
                        )
                    }
                    SearchableSetting("theme.tabletInterface") {
                        DropdownListSettingItem(
                            title = stringResource(R.string.tabletInterface),
                            selectedValue = appShell.tabletInterface,
                            displayEntries = stringArrayResource(R.array.tabletInterface),
                            entryValues = stringArrayResource(R.array.tabletInterface_value),
                            onValueChange = { onIntent(ThemeConfigIntent.SetTabletInterface(it)) }
                        )
                    }
                    SearchableSetting("theme.multi_pane_layout") {
                        DropdownListSettingItem(
                            title = stringResource(R.string.multi_pane_layout),
                            selectedValue = appShell.multiPaneMode,
                            displayEntries = stringArrayResource(R.array.multi_pane_layout_entries),
                            entryValues = stringArrayResource(R.array.multi_pane_layout_values),
                            onValueChange = { onIntent(ThemeConfigIntent.SetMultiPaneMode(it)) },
                        )
                    }
                }

                SplicedColumnGroup(title = stringResource(R.string.book_info_page)) {
                    SearchableSetting("theme.book_info_follow_cover_color") {
                        SwitchSettingItem(
                            title = stringResource(R.string.book_info_follow_cover_color),
                            description = stringResource(R.string.book_info_follow_cover_color_summary),
                            checked = theme.bookInfoFollowCoverColor,
                            onCheckedChange = { value -> updateTheme { it.copy(bookInfoFollowCoverColor = value) } }
                        )
                    }
                    SearchableSetting("theme.book_info_network_cover_background") {
                        DropdownListSettingItem(
                            title = stringResource(R.string.book_info_network_cover_background),
                            selectedValue = theme.bookInfoNetworkCoverBackground,
                            displayEntries = stringArrayResource(R.array.book_info_background_blur_entries),
                            entryValues = stringArrayResource(R.array.book_info_background_blur_values),
                            onValueChange = { value ->
                                updateTheme { it.copy(bookInfoNetworkCoverBackground = value) }
                            }
                        )
                    }
                    SearchableSetting("theme.book_info_default_cover_background") {
                        DropdownListSettingItem(
                            title = stringResource(R.string.book_info_default_cover_background),
                            selectedValue = theme.bookInfoDefaultCoverBackground,
                            displayEntries = stringArrayResource(R.array.book_info_background_blur_entries),
                            entryValues = stringArrayResource(R.array.book_info_background_blur_values),
                            onValueChange = { value ->
                                updateTheme { it.copy(bookInfoDefaultCoverBackground = value) }
                            }
                        )
                    }
                    SearchableSetting("theme.book_info_author_search_fallback") {
                        SwitchSettingItem(
                            title = stringResource(R.string.book_info_author_search_fallback),
                            description = stringResource(R.string.book_info_author_search_fallback_summary),
                            checked = theme.bookInfoAuthorSearchFallback,
                            onCheckedChange = { value ->
                                updateTheme { it.copy(bookInfoAuthorSearchFallback = value) }
                            }
                        )
                    }
                }

                SplicedColumnGroup(title = stringResource(R.string.eye_protection)) {
                    SearchableSetting("theme.eye_protection_enabled") {
                        SwitchSettingItem(
                            title = stringResource(R.string.eye_protection_enabled),
                            description = stringResource(R.string.eye_protection_enabled_summary),
                            checked = theme.eyeProtectionEnabled,
                            onCheckedChange = { value -> updateTheme { it.copy(eyeProtectionEnabled = value) } }
                        )
                    }
                    SearchableSetting("theme.eye_protection_auto_night") {
                        SwitchSettingItem(
                            title = stringResource(R.string.eye_protection_auto_night),
                            description = stringResource(R.string.eye_protection_auto_night_summary),
                            checked = theme.eyeProtectionAutoNight,
                            onCheckedChange = { value -> updateTheme { it.copy(eyeProtectionAutoNight = value) } }
                        )
                    }
                    AnimatedVisibility(visible = theme.isEyeProtectionConfigured) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            SearchableSetting("theme.color_temperature") {
                                SliderSettingItem(
                                    title = stringResource(R.string.color_temperature),
                                    description = stringResource(R.string.color_temperature_summary, theme.colorTemperature),
                                    value = theme.colorTemperature.toFloat(),
                                    defaultValue = 50f,
                                    valueRange = 0f..100f,
                                    onValueChange = { value -> updateTheme { it.copy(colorTemperature = value.toInt()) } }
                                )
                            }
                            SearchableSetting("theme.eye_protection_schedule") {
                                SwitchSettingItem(
                                    title = stringResource(R.string.eye_protection_schedule),
                                    description = stringResource(R.string.eye_protection_schedule_summary),
                                    checked = theme.eyeProtectionSchedule,
                                    onCheckedChange = { value -> updateTheme { it.copy(eyeProtectionSchedule = value) } }
                                )
                            }
                            AnimatedVisibility(visible = theme.eyeProtectionSchedule) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    SearchableSetting("theme.eye_protection_start_time") {
                                        ClickableSettingItem(
                                            title = stringResource(R.string.eye_protection_start_time),
                                            option = theme.eyeProtectionStartTime,
                                            onClick = {
                                                onIntent(
                                                    ThemeConfigIntent.RequestTimePicker(
                                                        ThemeTimeField.EyeProtectionStart,
                                                        theme.eyeProtectionStartTime,
                                                    )
                                                )
                                            }
                                        )
                                    }
                                    SearchableSetting("theme.eye_protection_end_time") {
                                        ClickableSettingItem(
                                            title = stringResource(R.string.eye_protection_end_time),
                                            option = theme.eyeProtectionEndTime,
                                            onClick = {
                                                onIntent(
                                                    ThemeConfigIntent.RequestTimePicker(
                                                        ThemeTimeField.EyeProtectionEnd,
                                                        theme.eyeProtectionEndTime,
                                                    )
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SplicedColumnGroup {
                    SearchableSetting("theme.theme_config_reset_defaults") {
                        ClickableSettingItem(
                            title = stringResource(R.string.theme_config_reset_defaults),
                            description = stringResource(R.string.theme_config_reset_defaults_summary),
                            onClick = {
                                onIntent(ThemeConfigIntent.ShowDialog(ThemeConfigDialog.ResetDefaults))
                            }
                        )
                    }
                }
            }
        }
    }

    AppAlertDialog(
        show = state.activeDialog == ThemeConfigDialog.ResetDefaults,
        onDismissRequest = { onIntent(ThemeConfigIntent.DismissDialog) },
        title = stringResource(R.string.theme_config_reset_defaults),
        text = stringResource(R.string.theme_config_reset_defaults_confirm),
        confirmText = stringResource(R.string.reset),
        dismissText = stringResource(R.string.cancel),
        onConfirm = { onIntent(ThemeConfigIntent.ResetDefaults) },
        onDismiss = { onIntent(ThemeConfigIntent.DismissDialog) },
    )

    val timePickerDialog = state.activeDialog as? ThemeConfigDialog.TimePicker
    if (timePickerDialog != null) {
        TimePickerDialog(
            title = stringResource(
                when (timePickerDialog.field) {
                    ThemeTimeField.EyeProtectionStart -> R.string.eye_protection_start_time
                    ThemeTimeField.EyeProtectionEnd -> R.string.eye_protection_end_time
                }
            ),
            currentValue = timePickerDialog.currentValue,
            onDismissRequest = { onIntent(ThemeConfigIntent.DismissDialog) },
            onConfirm = { value ->
                onIntent(ThemeConfigIntent.SetTime(timePickerDialog.field, value))
                onIntent(ThemeConfigIntent.DismissDialog)
            },
        )
    }

    MainNavigationSettingsSheet(
        show = state.activeSheet == ThemeConfigSheet.MainNavigation,
        settings = appShell,
        onDismissRequest = { onIntent(ThemeConfigIntent.DismissSheet) },
        onSetVisible = { route, visible ->
            onIntent(ThemeConfigIntent.SetMainDestinationVisible(route, visible))
        },
        onSetOrder = { onIntent(ThemeConfigIntent.SetMainNavigationOrder(it)) },
        onSetDefault = { onIntent(ThemeConfigIntent.SetDefaultHomePage(it)) },
        onRequestNavigationIcon = { onIntent(ThemeConfigIntent.RequestNavigationIcon(it)) },
        onClearNavigationIcon = { onIntent(ThemeConfigIntent.SelectNavigationIcon(it, "")) },
        onSetLabelVisibilityMode = { onIntent(ThemeConfigIntent.SetLabelVisibilityMode(it)) },
    )

    TopBottomBarSettingsSheet(
        show = state.activeSheet == ThemeConfigSheet.TopBottomBar,
        appShell = appShell,
        theme = theme,
        isMiuixEngine = false,
        onDismissRequest = { onIntent(ThemeConfigIntent.DismissSheet) },
        onIntent = onIntent,
    )

    LauncherIconPickerSheet(
        show = state.activeSheet == ThemeConfigSheet.LauncherIcon,
        selectedValue = appShell.launcherIcon,
        onDismissRequest = { onIntent(ThemeConfigIntent.DismissSheet) },
        onValueChange = { onIntent(ThemeConfigIntent.SelectLauncherIcon(it)) }
    )

    FontSelectSheet(
        show = state.activeSheet == ThemeConfigSheet.Font,
        title = stringResource(R.string.font_setting),
        folderState = fontFolderState,
        selectedFontPath = theme.appFontPath,
        onDismissRequest = { onIntent(ThemeConfigIntent.DismissSheet) },
        onSelectFont = { onIntent(ThemeConfigIntent.SelectAppFont(it)) },
        onOpenFolderPicker = { onIntent(ThemeConfigIntent.RequestFontFolder) },
        startAction = {
            MediumTonalButton(
                icon = Icons.Default.Delete,
                contentDescription = stringResource(R.string.clear),
                onClick = {
                    onIntent(ThemeConfigIntent.ClearAppFont)
                    onIntent(ThemeConfigIntent.DismissSheet)
                }
            )
        },
        folderIcon = Icons.Default.Add,
        folderContentDescription = stringResource(R.string.select_folder),
        emptyText = stringResource(R.string.theme_config_no_font_files),
    )
}

@Composable
private fun TextAnimationSettings(
    level: TextAnimationLevel,
    onLevelChange: (TextAnimationLevel) -> Unit,
) {
    SearchableSetting("theme.text_animation_level") {
        DropdownListSettingItem(
            title = stringResource(R.string.text_animation_level),
            selectedValue = level.storedValue,
            displayEntries = TextAnimationLevel.entries.map {
                stringResource(
                    when (it) {
                        TextAnimationLevel.Slide -> R.string.text_animation_slide
                        TextAnimationLevel.Off -> R.string.close
                        TextAnimationLevel.Subtle -> R.string.text_animation_subtle
                        TextAnimationLevel.Standard -> R.string.text_animation_standard
                        TextAnimationLevel.Strong -> R.string.text_animation_strong
                    }
                )
            }.toTypedArray(),
            entryValues = TextAnimationLevel.entries.map { it.storedValue }.toTypedArray(),
            onValueChange = { onLevelChange(TextAnimationLevel.fromStoredValue(it)) },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ThemeModeSelector(
    selectedMode: String,
    onModeSelected: (String) -> Unit
) {
    val modes = listOf(
        Triple("0", stringResource(R.string.flow_sys), Icons.Filled.BrightnessMedium),
        Triple("1", stringResource(R.string.light_mode), Icons.Filled.LightMode),
        Triple("2", stringResource(R.string.dark_mode), Icons.Filled.DarkMode)
    )
    val selectedIndex = modes.indexOfFirst { it.first == selectedMode }.coerceAtLeast(0)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        val modifiers = listOf(Modifier.weight(1.2f), Modifier.weight(1f), Modifier.weight(1f))
        modes.forEachIndexed { index, (value, label, icon) ->
            ToggleButton(
                checked = selectedIndex == index,
                onCheckedChange = { onModeSelected(value) },
                modifier = modifiers[index].semantics { role = Role.RadioButton },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
            ) {
                Icon(imageVector = icon, contentDescription = null)
                Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
                Text(text = label, overflow = TextOverflow.Ellipsis, maxLines = 1)
            }
        }
    }
}
