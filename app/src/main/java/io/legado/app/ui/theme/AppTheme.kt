package io.legado.app.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Density
import com.materialkolor.PaletteStyle
import io.legado.app.domain.model.settings.AppUiConfiguration
import top.yukonga.miuix.kmp.theme.ColorSchemeMode

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppTheme(
    configuration: AppUiConfiguration,
    darkTheme: Boolean = configuration.isDarkTheme,
    applyBackground: Boolean = true,
    content: @Composable () -> Unit
) {
    val currentContent by rememberUpdatedState(content)
    val themedContent = remember { movableContentOf { currentContent() } }
    CompositionLocalProvider(LocalAppUiConfiguration provides configuration) {
        if (LocalInspectionMode.current) {
            AppThemePreview(darkTheme, applyBackground, themedContent)
        } else {
            AppThemeActual(configuration, darkTheme, applyBackground, themedContent)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppThemePreview(
    darkTheme: Boolean,
    applyBackground: Boolean,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme()
    val themeColors = LegadoThemeMode(
        colorScheme = colorScheme,
        isDark = darkTheme,
        seedColor = Color.Unspecified,
        paletteStyle = PaletteStyle.TonalSpot,
        themeMode = if (darkTheme) ColorSchemeMode.Dark else ColorSchemeMode.Light,
        useDynamicColor = false,
        composeEngine = ComposeEngine.Material
    )
    CompositionLocalProvider(LocalLegadoThemeColors provides themeColors) {
        MaterialThemeWrapper(
            themeColors = themeColors,
            customFontFamily = null,
            applyBackground = applyBackground,
            content = content
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppThemeActual(
    configuration: AppUiConfiguration,
    darkTheme: Boolean,
    applyBackground: Boolean,
    content: @Composable () -> Unit
) {
    val themeSettings = configuration.theme
    val isPureBlack = themeSettings.isPureBlack
    val currentDensity = LocalDensity.current
    val fontScale = resolveAppFontScale(configuration.appShell.fontScale)
    val appDensity = remember(currentDensity.density, fontScale) {
        Density(currentDensity.density, fontScale)
    }
    val customFontFamily = rememberCustomFont(themeSettings.appFontPath)

    val colorScheme = remember(darkTheme, isPureBlack) {
        ThemeEngine.getColorScheme(darkTheme = darkTheme, isAmoled = isPureBlack)
    }
    val themeColors = remember(colorScheme, darkTheme) {
        LegadoThemeMode(
            colorScheme = colorScheme,
            isDark = darkTheme,
            seedColor = colorScheme.primary,
            paletteStyle = PaletteStyle.TonalSpot,
            themeMode = ColorSchemeMode.System,
            useDynamicColor = false,
            composeEngine = ComposeEngine.Material
        )
    }

    CompositionLocalProvider(
        LocalLegadoThemeColors provides themeColors,
        LocalDensity provides appDensity,
    ) {
        MaterialThemeWrapper(
            themeColors = themeColors,
            customFontFamily = customFontFamily,
            applyBackground = applyBackground,
            content = content,
        )
    }
}
