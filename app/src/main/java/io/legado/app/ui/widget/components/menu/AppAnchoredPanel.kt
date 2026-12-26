package io.legado.app.ui.widget.components.menu

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenu

/**
 * 任意内容弹层的统一入口：带搜索框、复杂行或长列表的面板走这里。
 *
 * 触发器默认由组件渲染，[trigger] 为纯展示内容（见 [AppMenuTriggerScope]），
 * 由入口包装成唯一可点控件。面板内容通过 `dismiss` 参数取得关闭回调。
 *
 * [externalTrigger] 是**兼容路径**：调用方自己渲染可点按钮（如顶栏的 `TopBarActionButton`），
 * 通过 [AppMenuTriggerScope.open] / [AppMenuTriggerScope.modifier] 接入，本入口只接管弹层分派。
 * 用于保留既有按钮外观的顶栏溢出菜单；该路径不再包可点节点，因此 [trigger] 里的按钮必须自己
 * 调 [AppMenuTriggerScope.open]，且 [width] 不生效。
 */
@Composable
fun AppAnchoredPanel(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 280.dp,
    externalTrigger: Boolean = false,
    trigger: @Composable AppMenuTriggerScope.() -> Unit,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    if (externalTrigger) {
        ExternalTriggerPanel(expanded, onExpandedChange, modifier, trigger, content)
        return
    }
    val scope = remember(onExpandedChange) {
        AppMenuTriggerScopeImpl(Modifier) { onExpandedChange(true) }
    }
    Box {
        Box(
            scope.modifier.clickable { onExpandedChange(true) },
        ) { scope.trigger() }
        RoundDropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = modifier,
            content = content,
        )
    }
}

/** 兼容路径：调用方按钮 + 统一弹层分派，结构与收编前的 `TopBarOverflowMenu` 一致。 */
@Composable
private fun ExternalTriggerPanel(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier,
    trigger: @Composable AppMenuTriggerScope.() -> Unit,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    val scope = remember(onExpandedChange) {
        AppMenuTriggerScopeImpl(Modifier) { onExpandedChange(true) }
    }
    Box {
        scope.trigger()
        RoundDropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = modifier,
            content = content,
        )
    }
}
