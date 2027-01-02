package io.legado.app.ui.book.read

/**
 * 阅读菜单底部安全区策略（纯逻辑，便于单测）。
 *
 * Android 三键导航与全手势导航的底部规则不同：
 * 1. 三键导航：底部有系统按键栏，优先采用真实导航栏 inset；
 *    部分 ROM 在沉浸式下把 inset 报成 0 时，兜底 48dp 避免底部按钮落入虚拟按键区。
 * 2. 全手势导航：系统没有底部按键栏，真实手势 inset 是多少就留多少；
 *    MIUI 全手势会把手势 inset 报成 0，实测此时底部按钮可见且可点击，
 *    不能再人为塞入 56dp 常数把整个菜单顶高。
 */
object ReadMenuSafeAreaPolicy {

    const val NAVIGATION_MODE_GESTURE = 2
    const val BUTTON_NAV_FALLBACK_DP = 48f

    fun resolveBottomInsetDp(
        currentNavBarDp: Float,
        gestureBottomInsetDp: Float,
        lastValidNavBarDp: Float,
        navigationMode: Int,
    ): Float {
        val actual = maxOf(
            currentNavBarDp.coerceAtLeast(0f),
            gestureBottomInsetDp.coerceAtLeast(0f),
        )
        if (navigationMode == NAVIGATION_MODE_GESTURE) return actual
        if (actual > 0f) return actual
        val remembered = lastValidNavBarDp.coerceAtLeast(0f)
        return if (remembered > 0f) remembered else BUTTON_NAV_FALLBACK_DP
    }
}
