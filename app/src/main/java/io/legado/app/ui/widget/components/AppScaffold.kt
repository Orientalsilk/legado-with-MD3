package io.legado.app.ui.widget.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LegadoTheme

/**
 * 应用页面骨架。
 *
 * 主题精简为单一 Material 3 后，页面统一使用实色背景与标准 Scaffold，
 * 不再根据旧引擎切换模糊、液态玻璃、背景图采样或特殊顶栏宿主。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScaffold(
    modifier: Modifier = Modifier,
    topBar: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    contentColor: Color = contentColorFor(LegadoTheme.colorScheme.surface),
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    alwaysDrawBehindBars: Boolean = false,
    /** 保留参数以兼容既有调用方；Material-only 骨架不再进行内容采样。 */
    @Suppress("UNUSED_PARAMETER")
    disableContentSampling: Boolean = false,
    /** 页面级浮层，绘制在正文 padding 之外。 */
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = { topBar?.invoke() },
            bottomBar = { bottomBar?.invoke() },
            snackbarHost = snackbarHost,
            floatingActionButton = floatingActionButton,
            floatingActionButtonPosition = floatingActionButtonPosition,
            containerColor = LegadoTheme.colorScheme.background,
            contentColor = contentColor,
            contentWindowInsets = contentWindowInsets,
        ) { paddingValues ->
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (alwaysDrawBehindBars) {
                                Modifier
                            } else {
                                Modifier
                                    .padding(paddingValues)
                                    .consumeWindowInsets(paddingValues)
                            }
                        )
                ) {
                    content(if (alwaysDrawBehindBars) paddingValues else PaddingValues(0.dp))
                }
                Box(modifier = Modifier.fillMaxSize(), content = overlay)
            }
        }
    }
}