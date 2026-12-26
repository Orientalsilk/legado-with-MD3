package io.legado.app.ui.widget.components.topbar

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.legado.app.R
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.icon.AppIcons
import io.legado.app.ui.widget.components.menu.AppActionGroup
import io.legado.app.ui.widget.components.menu.AppActionMenu
import io.legado.app.ui.widget.components.menu.AppAnchoredPanel
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun TopBarOverflowMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    // 弹层统一由 AppAnchoredPanel 分派；externalTrigger 保留顶栏按钮外观，
    // 按钮通过 scope.open() 打开面板。
    AppAnchoredPanel(
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        externalTrigger = true,
        trigger = {
            TopBarActionButton(
                onClick = { open() },
                imageVector = AppIcons.MoreVert,
                contentDescription = stringResource(R.string.more_menu),
                modifier = this.modifier,
            )
        },
        content = content,
    )
}

/**
 * 声明式顶栏溢出菜单：整组条目与按钮一起交给 [AppActionMenu]。
 *
 * 只用于「静态命令 + 分段线」这类可声明的菜单；含搜索框、伪子菜单、动态长列表或需要
 * 自绘行的复杂面板仍走 [TopBarOverflowMenu] 的 content 路径。
 */
@Composable
internal fun TopBarActionMenu(
    groups: ImmutableList<AppActionGroup>,
    onAction: (String) -> Unit,
) {
    AppActionMenu(groups = groups, onAction = onAction) {
        AppIcon(
            imageVector = AppIcons.MoreVert,
            contentDescription = stringResource(R.string.more_menu),
            modifier = this.modifier,
        )
    }
}
