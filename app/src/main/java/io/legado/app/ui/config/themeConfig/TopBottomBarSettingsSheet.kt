package io.legado.app.ui.config.themeConfig

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.domain.model.settings.AppShellSettings
import io.legado.app.domain.model.settings.ThemeSettings
import io.legado.app.ui.widget.components.coui.appVerticalScroll
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.settingItem.CompactSwitchSettingItem
import io.legado.app.ui.widget.components.settingItem.SliderSettingItem

@Composable
fun TopBottomBarSettingsSheet(
    show: Boolean,
    appShell: AppShellSettings,
    theme: ThemeSettings,
    isMiuixEngine: Boolean,
    onDismissRequest: () -> Unit,
    onIntent: (ThemeConfigIntent) -> Unit,
) {
    fun updateTheme(transform: (ThemeSettings) -> ThemeSettings) =
        onIntent(ThemeConfigIntent.UpdateTheme(transform))

    AppModalBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.top_bottom_bar_settings),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .appVerticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // 主题精简后只保留真正影响布局的选项；液态玻璃、模糊、按钮风格统一走实色 Material。
            CompactSwitchSettingItem(
                title = stringResource(R.string.use_flexible_top_bar),
                checked = theme.useFlexibleTopAppBar,
                onCheckedChange = { checked ->
                    updateTheme { current -> current.copy(useFlexibleTopAppBar = checked) }
                },
            )
            CompactSwitchSettingItem(
                title = stringResource(R.string.show_bottom_nav),
                description = stringResource(R.string.be_swiped),
                checked = appShell.showBottomView,
                onCheckedChange = { onIntent(ThemeConfigIntent.SetShowBottomView(it)) },
            )
            CompactSwitchSettingItem(
                title = stringResource(R.string.floating_bottom_bar),
                description = stringResource(R.string.floating_bottom_bar_summary),
                checked = appShell.useFloatingBottomBar,
                onCheckedChange = { onIntent(ThemeConfigIntent.SetUseFloatingBottomBar(it)) },
            )
            SliderSettingItem(
                title = stringResource(R.string.top_bar_opacity),
                description = stringResource(R.string.top_bar_opacity_summary, theme.topBarOpacity),
                value = theme.topBarOpacity.toFloat(),
                defaultValue = 100f,
                valueRange = 0f..100f,
                onValueChange = { value ->
                    updateTheme { current -> current.copy(topBarOpacity = value.toInt()) }
                },
            )
            SliderSettingItem(
                title = stringResource(R.string.bottom_bar_opacity),
                description = stringResource(R.string.bottom_bar_opacity_summary, theme.bottomBarOpacity),
                value = theme.bottomBarOpacity.toFloat(),
                defaultValue = 100f,
                valueRange = 0f..100f,
                onValueChange = { value ->
                    updateTheme { current -> current.copy(bottomBarOpacity = value.toInt()) }
                },
            )
        }
    }
}