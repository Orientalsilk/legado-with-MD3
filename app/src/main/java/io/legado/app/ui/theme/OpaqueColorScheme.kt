package io.legado.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

/** 透明主题已移除，始终沿用当前 Material 3 配色。 */
@Composable
fun rememberOpaqueColorScheme(): ColorScheme = LocalLegadoThemeColors.current.colorScheme
