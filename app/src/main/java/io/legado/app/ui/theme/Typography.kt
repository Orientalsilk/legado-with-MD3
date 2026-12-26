package io.legado.app.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 统一的排版层级：标题收紧字距并用 SemiBold 建立清晰的主次，正文保持常规字重，
 * 标签用 Medium。Material 默认标题 400 字重在大屏上偏轻，这里集中修正，
 * 顶栏、弹层、设置项与列表标题会一起保持一致。
 */
fun Typography.refinedForLegado(): Typography {
    return copy(
        headlineLarge = headlineLarge.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp
        ),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.sp
        ),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontWeight = FontWeight.Normal, lineHeight = 24.sp),
        bodyMedium = bodyMedium.copy(fontWeight = FontWeight.Normal, lineHeight = 21.sp),
        bodySmall = bodySmall.copy(fontWeight = FontWeight.Normal, lineHeight = 18.sp),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.Medium),
        labelMedium = labelMedium.copy(fontWeight = FontWeight.Medium),
        labelSmall = labelSmall.copy(fontWeight = FontWeight.Medium),
    )
}

fun Typography.withFontFamily(fontFamily: FontFamily?): Typography {
    if (fontFamily == null) return this
    return copy(
        headlineLarge = headlineLarge.copy(fontFamily = fontFamily),
        headlineMedium = headlineMedium.copy(fontFamily = fontFamily),
        headlineSmall = headlineSmall.copy(fontFamily = fontFamily),
        titleLarge = titleLarge.copy(fontFamily = fontFamily),
        titleMedium = titleMedium.copy(fontFamily = fontFamily),
        titleSmall = titleSmall.copy(fontFamily = fontFamily),
        bodyLarge = bodyLarge.copy(fontFamily = fontFamily),
        bodyMedium = bodyMedium.copy(fontFamily = fontFamily),
        bodySmall = bodySmall.copy(fontFamily = fontFamily),
        labelLarge = labelLarge.copy(fontFamily = fontFamily),
        labelMedium = labelMedium.copy(fontFamily = fontFamily),
        labelSmall = labelSmall.copy(fontFamily = fontFamily),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun Typography.toLegadoTypography(): LegadoTypography {
    return LegadoTypography(
        headlineLarge = headlineLarge,
        headlineLargeEmphasized = headlineLarge.copy(fontWeight = FontWeight.SemiBold),
        headlineMedium = headlineMedium,
        headlineMediumEmphasized = headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = headlineSmall,
        headlineSmallEmphasized = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge,
        titleLargeEmphasized = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium,
        titleMediumEmphasized = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall,
        titleSmallEmphasized = titleSmall.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge,
        bodyLargeEmphasized = bodyLarge.copy(fontWeight = FontWeight.Medium),
        bodyMedium = bodyMedium,
        bodyMediumEmphasized = bodyMedium.copy(fontWeight = FontWeight.Medium),
        bodySmall = bodySmall,
        bodySmallEmphasized = bodySmall.copy(fontWeight = FontWeight.Medium),
        labelLarge = labelLarge,
        labelLargeEmphasized = labelLarge.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = labelMedium,
        labelMediumEmphasized = labelMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = labelSmall,
        labelSmallEmphasized = labelSmall.copy(fontWeight = FontWeight.SemiBold)
    )
}

fun LegadoTypography.withFont(fontFamily: FontFamily?): LegadoTypography {
    if (fontFamily == null) return this
    return copy(
        headlineLarge = headlineLarge.copy(fontFamily = fontFamily),
        headlineLargeEmphasized = headlineLargeEmphasized.copy(fontFamily = fontFamily),
        headlineMedium = headlineMedium.copy(fontFamily = fontFamily),
        headlineMediumEmphasized = headlineMediumEmphasized.copy(fontFamily = fontFamily),
        headlineSmall = headlineSmall.copy(fontFamily = fontFamily),
        headlineSmallEmphasized = headlineSmallEmphasized.copy(fontFamily = fontFamily),
        titleLarge = titleLarge.copy(fontFamily = fontFamily),
        titleLargeEmphasized = titleLargeEmphasized.copy(fontFamily = fontFamily),
        titleMedium = titleMedium.copy(fontFamily = fontFamily),
        titleMediumEmphasized = titleMediumEmphasized.copy(fontFamily = fontFamily),
        titleSmall = titleSmall.copy(fontFamily = fontFamily),
        titleSmallEmphasized = titleSmallEmphasized.copy(fontFamily = fontFamily),
        bodyLarge = bodyLarge.copy(fontFamily = fontFamily),
        bodyLargeEmphasized = bodyLargeEmphasized.copy(fontFamily = fontFamily),
        bodyMedium = bodyMedium.copy(fontFamily = fontFamily),
        bodyMediumEmphasized = bodyMediumEmphasized.copy(fontFamily = fontFamily),
        bodySmall = bodySmall.copy(fontFamily = fontFamily),
        bodySmallEmphasized = bodySmallEmphasized.copy(fontFamily = fontFamily),
        labelLarge = labelLarge.copy(fontFamily = fontFamily),
        labelLargeEmphasized = labelLargeEmphasized.copy(fontFamily = fontFamily),
        labelMedium = labelMedium.copy(fontFamily = fontFamily),
        labelMediumEmphasized = labelMediumEmphasized.copy(fontFamily = fontFamily),
        labelSmall = labelSmall.copy(fontFamily = fontFamily),
        labelSmallEmphasized = labelSmallEmphasized.copy(fontFamily = fontFamily)
    )
}
