package io.legado.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import io.legado.app.ui.theme.colorScheme.NeutralColorScheme

/** 单一 Material 3 中性色板；不再内置多套预设、动态取色或自定义配色。 */
object ThemeEngine {

    fun getColorScheme(
        darkTheme: Boolean,
        isAmoled: Boolean = false,
    ): ColorScheme {
        val colors = NeutralColorScheme.getColorScheme(darkTheme)
        if (!darkTheme || !isAmoled) return colors
        return colors.copy(
            surface = Color.Black,
            background = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF0A0A0A),
            surfaceContainer = Color(0xFF121212),
            surfaceContainerHigh = Color(0xFF171717),
            surfaceContainerHighest = Color(0xFF1F1F1F),
            surfaceVariant = Color(0xFF242A2C),
            outlineVariant = Color(0xFF2E3538),
        )
    }
}
