package io.legado.app.ui.widget.components.modalBottomSheet

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.SheetValue.Expanded
import androidx.compose.material3.SheetValue.Hidden
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalLegadoThemeColors
import io.legado.app.ui.theme.ProvideAppContentColor
import io.legado.app.ui.theme.ProvideAppDensity
import io.legado.app.ui.theme.ProvidePopupThemeOverride
import io.legado.app.ui.theme.ThemeOverrideState
import io.legado.app.ui.theme.rememberPopupThemeOverride

/**
 * 保留历史枚举名以兼容调用方；单一 Material 面板下不再区分停靠策略。
 */
enum class MochiSheetLayout {
    /** 按内容高度停靠，超过可用高度时停在全屏；滚动由调用方自己的容器负责。 */
    HalfScreen,

    /** 同 [HalfScreen]；保留名称以兼容已有调用方。 */
    FullScreen,

    /** 按内容高度停靠，超过可用高度时停在全屏；面板自带可滚正文，调用方不要再套滚动容器。 */
    Compact,

    /** 同 [Compact]，显式声明贴合内容；面板自带可滚正文，调用方不要再套滚动容器。 */
    FitContent,

    /** Use the modal window for callers that depend on its presentation contract. */
    Compatibility,
}

/**
 * 面板内容的 locals 包装：把宿主侧捕获的页面级色板覆盖带进独立窗口组合，
 * 并重新提供应用字体缩放密度与内容前景色。
 */
@Composable
private fun SheetLocals(
    sheetContentColor: Color,
    themeOverride: State<ThemeOverrideState?>,
    content: @Composable () -> Unit,
) {
    ProvidePopupThemeOverride(themeOverride) {
        ProvideAppDensity {
            ProvideAppContentColor(sheetContentColor) {
                content()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppModalBottomSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    startAction: @Composable (() -> Unit)? = null,
    endAction: @Composable (() -> Unit)? = null,
    animateContentSize: Boolean = true,
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.modalWindowInsets },
    contentPaddingEnabled: Boolean = true,
    sheetGesturesEnabled: Boolean = true,
    mochiLayout: MochiSheetLayout = MochiSheetLayout.HalfScreen,
    content: @Composable ColumnScope.() -> Unit
) {
    if (!show) return
    val colorScheme = LocalLegadoThemeColors.current.colorScheme
    val sheetContainerColor = LegadoTheme.colorScheme.surfaceContainer
    val sheetContentColor = LegadoTheme.colorScheme.onSurface
    val sheetDragHandleColor = LegadoTheme.colorScheme.onSurfaceVariant
    // 在宿主 composition 里捕获页面级色板覆盖，交给内容侧带到独立窗口组合。
    val themeOverride = rememberPopupThemeOverride()
    val sheetState = rememberBottomSheetState(
        initialValue = Hidden,
        enabledValues = setOf(Hidden, Expanded)
    )
    val density = LocalDensity.current
    val maxHeight = with(density) {
        val containerHeight = LocalWindowInfo.current.containerSize.height.toDp()
        containerHeight * 0.8f
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        motionScheme = MotionScheme.expressive(),
        shapes = Shapes()
    ) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            shape = BottomSheetDefaults.ExpandedShape,
            containerColor = sheetContainerColor,
            contentColor = sheetContentColor,
            dragHandle = {
                BottomSheetDefaults.DragHandle(color = sheetDragHandleColor)
            },
            contentWindowInsets = contentWindowInsets,
            sheetGesturesEnabled = sheetGesturesEnabled,
        ) {
            SheetLocals(sheetContentColor, themeOverride) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .let {
                            if (contentPaddingEnabled) {
                                it.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                            } else {
                                it
                            }
                        }
                        .heightIn(max = maxHeight)
                        .let { contentModifier ->
                            if (animateContentSize) contentModifier.animateContentSize() else contentModifier
                        }
                        .then(modifier)
                ) {
                    val hasHeader = !title.isNullOrEmpty() || startAction != null || endAction != null
                    if (hasHeader) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (startAction != null) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .let {
                                            if (contentPaddingEnabled) it else it.padding(start = 16.dp)
                                        }
                                ) {
                                    startAction()
                                }
                            }

                            if (!title.isNullOrEmpty()) {
                                Text(
                                    text = title,
                                    style = LegadoTheme.typography.titleMediumEmphasized,
                                    color = sheetContentColor,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 56.dp)
                                )
                            }

                            if (endAction != null) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .let {
                                            if (contentPaddingEnabled) it else it.padding(end = 16.dp)
                                        }
                                ) {
                                    endAction()
                                }
                            }
                        }
                    }

                    content()
                }
            }
        }
    }
}

/**
 * 专为 nullable 数据设计的 AppModalBottomSheet 重载。
 * 当 [data] 不为 null 时显示弹窗；当 [data] 变为 null 时，自动缓存最后一次数据并播放退出动画。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> AppModalBottomSheet(
    data: T?,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    startAction: @Composable (() -> Unit)? = null,
    endAction: @Composable (() -> Unit)? = null,
    animateContentSize: Boolean = true,
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.modalWindowInsets },
    sheetGesturesEnabled: Boolean = true,
    mochiLayout: MochiSheetLayout = MochiSheetLayout.HalfScreen,
    content: @Composable ColumnScope.(T) -> Unit
) {
    var cachedData by remember { mutableStateOf(data) }

    if (data != null) {
        cachedData = data
    }

    val currentData = cachedData
    AppModalBottomSheet(
        show = data != null,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        title = title,
        startAction = startAction,
        endAction = endAction,
        animateContentSize = animateContentSize,
        contentWindowInsets = contentWindowInsets,
        sheetGesturesEnabled = sheetGesturesEnabled,
        mochiLayout = mochiLayout,
        content = {
            if (currentData != null) {
                content(currentData)
            }
        }
    )
}