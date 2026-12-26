package io.legado.app.ui.theme

import com.materialkolor.PaletteStyle

/**
 * 精简后的主题解析器：应用 UI 固定使用 Material 3，旧配置中的引擎/配色值
 * 统一回落到 Material 与中性色板，避免升级后闪退或丢失设置。
 */
object ThemeResolver {

    internal const val COMPOSE_ENGINE_COUI = "coui"

    fun resolveThemeMode(value: String): AppThemeMode = AppThemeMode.Default

    fun resolvePaletteStyle(value: String?): PaletteStyle = PaletteStyle.TonalSpot

    fun resolveContrastLevel(value: String = "Default"): Double = 0.0

    fun resolveComposeEngine(value: String): ComposeEngine = ComposeEngine.Material

    internal fun useFloatingBottomBar(engine: ComposeEngine, preference: Boolean): Boolean = preference

    /** 模糊/玻璃效果已从应用主题中移除。 */
    fun isBlurSupported(): Boolean = false

    fun isCouiSupported(): Boolean = false

    fun resolveColorSpecVersion(colorSpec: ThemeColorSpec): com.materialkolor.dynamiccolor.ColorSpec.SpecVersion =
        com.materialkolor.dynamiccolor.ColorSpec.SpecVersion.SPEC_2021

    fun resolveColorSpecFromMaterialVersion(value: String?): ThemeColorSpec = ThemeColorSpec.SPEC_2021
}
