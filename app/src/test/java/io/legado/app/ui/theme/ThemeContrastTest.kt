package io.legado.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class ThemeContrastTest {

    private fun linear(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Double =
        0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun assertContrast(label: String, fg: Color, bg: Color, min: Double) {
        val actual = contrast(fg, bg)
        assertTrue("$label contrast $actual < $min", actual >= min)
    }

    @Test
    fun textAndInteractiveRolesMeetContrastInLightAndDark() {
        val schemes: List<Pair<String, ColorScheme>> = listOf(
            "light" to ThemeEngine.getColorScheme(darkTheme = false),
            "dark" to ThemeEngine.getColorScheme(darkTheme = true),
        )
        for ((name, scheme) in schemes) {
            assertContrast("$name onSurface/surface", scheme.onSurface, scheme.surface, 4.5)
            assertContrast("$name onBackground/background", scheme.onBackground, scheme.background, 4.5)
            assertContrast("$name onSurfaceVariant/surface", scheme.onSurfaceVariant, scheme.surface, 4.5)
            assertContrast("$name primary/background", scheme.primary, scheme.background, 4.5)
            assertContrast("$name onPrimary/primary", scheme.onPrimary, scheme.primary, 4.5)
            assertContrast("$name outline/surface", scheme.outline, scheme.surface, 3.0)
        }
    }

    @Test
    fun amoledContainersStayDarkInsteadOfGrayBlocks() {
        val amoled = ThemeEngine.getColorScheme(darkTheme = true, isAmoled = true)
        assertTrue(amoled.surface == Color.Black)
        assertTrue(amoled.background == Color.Black)
        assertTrue(amoled.surfaceContainerHigh.red <= 0.12f)
        assertTrue(amoled.surfaceContainerHighest.red <= 0.15f)
    }
}
