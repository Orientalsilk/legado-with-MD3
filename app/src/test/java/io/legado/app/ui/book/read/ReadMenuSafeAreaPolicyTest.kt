package io.legado.app.ui.book.read

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadMenuSafeAreaPolicyTest {

    @Test
    fun gestureNavigationDoesNotInventBottomHeightWhenSystemReportsZero() {
        assertEquals(
            0f,
            ReadMenuSafeAreaPolicy.resolveBottomInsetDp(
                currentNavBarDp = 0f,
                gestureBottomInsetDp = 0f,
                lastValidNavBarDp = 48f,
                navigationMode = ReadMenuSafeAreaPolicy.NAVIGATION_MODE_GESTURE,
            ),
        )
    }

    @Test
    fun gestureNavigationKeepsRealGestureInset() {
        assertEquals(
            24f,
            ReadMenuSafeAreaPolicy.resolveBottomInsetDp(
                currentNavBarDp = 0f,
                gestureBottomInsetDp = 24f,
                lastValidNavBarDp = 0f,
                navigationMode = ReadMenuSafeAreaPolicy.NAVIGATION_MODE_GESTURE,
            ),
        )
    }

    @Test
    fun buttonNavigationUsesRealNavigationBarHeight() {
        assertEquals(
            48f,
            ReadMenuSafeAreaPolicy.resolveBottomInsetDp(
                currentNavBarDp = 48f,
                gestureBottomInsetDp = 0f,
                lastValidNavBarDp = 0f,
                navigationMode = 0,
            ),
        )
    }

    @Test
    fun buttonNavigationFallsBackToRememberedHeightThen48Dp() {
        assertEquals(
            48f,
            ReadMenuSafeAreaPolicy.resolveBottomInsetDp(
                currentNavBarDp = 0f,
                gestureBottomInsetDp = 0f,
                lastValidNavBarDp = 0f,
                navigationMode = 0,
            ),
        )
        assertEquals(
            52f,
            ReadMenuSafeAreaPolicy.resolveBottomInsetDp(
                currentNavBarDp = 0f,
                gestureBottomInsetDp = 0f,
                lastValidNavBarDp = 52f,
                navigationMode = 0,
            ),
        )
    }

    @Test
    fun actualInsetWinsOverNegativeOrInvalidValues() {
        assertEquals(
            16f,
            ReadMenuSafeAreaPolicy.resolveBottomInsetDp(
                currentNavBarDp = -1f,
                gestureBottomInsetDp = 16f,
                lastValidNavBarDp = 48f,
                navigationMode = 0,
            ),
        )
    }
}
