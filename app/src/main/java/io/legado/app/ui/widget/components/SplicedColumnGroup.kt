package io.legado.app.ui.widget.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.AppDimens
import io.legado.app.ui.theme.AppShapes
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.title.AdaptiveTitle

// 保留旧符号以兼容设置项组件；主题精简后设置分组始终走统一的 Material 样式。
internal val LocalMochiSettingsGroup = staticCompositionLocalOf { false }
internal val LocalCouiSettingsGroup = staticCompositionLocalOf<CouiSettingsGroupState?> { null }

/** 标记当前设置项位于 [SplicedColumnGroup] 的统一容器内：子项自身不再重复画卡片。 */
internal val LocalSplicedColumnGroup = staticCompositionLocalOf { false }

internal class CouiSettingsGroupState

val LocalSplicedColumnGroupState = compositionLocalOf {
    SplicedColumnGroupState(
        enableItemDivider = false,
        currentIndex = { 0 },
        incrementIndex = {}
    )
}

data class SplicedColumnGroupState(
    val enableItemDivider: Boolean,
    val currentIndex: () -> Int,
    val incrementIndex: () -> Unit
)

@Composable
fun SplicedColumnGroup(
    modifier: Modifier = Modifier,
    title: String = "",
    items: @Composable ColumnScope.() -> Unit,
) {
    // 旧配置里的圆角覆盖、描边、分割线开关不再生效，避免升级后旧值破坏统一外观。
    val idleGroupState = remember {
        SplicedColumnGroupState(
            enableItemDivider = false,
            currentIndex = { 0 },
            incrementIndex = {}
        )
    }

    Column(
        modifier = modifier.padding(top = AppDimens.GroupGap / 2, bottom = AppDimens.GroupGap / 2)
    ) {
        if (title.isNotEmpty()) {
            AdaptiveTitle(
                text = title,
                modifier = Modifier
                    .padding(start = AppDimens.PageHorizontal, bottom = AppDimens.GroupTitleBottom)
                    .semantics { heading() }
            )
        }
        CompositionLocalProvider(
            LocalSplicedColumnGroupState provides idleGroupState,
            LocalSplicedColumnGroup provides true
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(AppShapes.Card))
                    .background(LegadoTheme.colorScheme.surfaceContainerLow)
                    .animateContentSize()
            ) {
                items()
            }
        }
    }
}

@Composable
fun SplicedColumnDivider() {
    // 统一使用表面色与留白区分设置项，不再绘制分割线。
}

@Composable
fun SettingItemWithDivider(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(modifier = modifier) {
        Column(modifier = Modifier) {
            content()
        }
    }
}