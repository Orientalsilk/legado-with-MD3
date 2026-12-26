package io.legado.app.ui.widget.components.menu

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.divider.PillDivider
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenu
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenuItem
import io.legado.app.ui.widget.components.topbar.TopBarActionSurface
import kotlinx.collections.immutable.ImmutableList

/**
 * 命令菜单的统一入口：业务提供分组/命令与稳定 ID 回调 [onAction]。
 *
 * [trigger] 是纯展示内容（见 [AppMenuTriggerScope]），由入口包装成唯一可点控件。
 * 弹层复用 [RoundDropdownMenu] + [RoundDropdownMenuItem]；该组件只有
 * `isSelected`，故 `checked` 与 `selected` 一样降级为高亮 + `semantics.selected`，不静默丢勾选态。
 *
 * 分段线口径：产品允许分组标题不保留文字，[AppAction.dividerBefore]、
 * [AppAction.groupTitleBefore] 与 [AppActionGroup.title] 由 [dividerBeforeAt] 统一降级为
 * 纯分段线，不渲染标题文本；多 group 时第 2 组起自动补线。
 * 无级联能力，子菜单显式平铺为普通项，不静默丢子项 ID。
 *
 * [embeddedExpanded] 非 `null` 时进入受控弹层模式：只渲染弹层，不渲染 trigger 包装，
 * 开合由调用方经 [onDismissRequest] 收口；锚点取调用方放置本组件的容器矩形，因此该容器必须有尺寸。
 * 与 [AppChoiceDropdown] 的同名参数同语义，用于「展开态要驱动页面其它行为」的菜单。
 */
@Composable
fun AppActionMenu(
    groups: ImmutableList<AppActionGroup>,
    onAction: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    anchor: AppMenuAnchor = AppMenuAnchor.Icon,
    /**
     * `Row` 锚点的可访问名称。`Icon` 锚点由入口渲染按钮、名称取自 trigger 里的
     * contentDescription；`Row` 锚点只有一层 `Box(clickable)`，必须显式给出名称，
     * 否则 TalkBack 读不到这个「更多」按钮。
     */
    title: String? = null,
    /**
     * `Row` 锚点触发内容的形状。
     *
     * 入口只包一层可点节点（矩形），触发内容自己画圆角按钮时，M3 水波纹会从四个角溢出，
     * 观感就是「按钮没有圆角」。Row 触发的惯例是图标按钮 / 胶囊（`RoundedCornerShape(50)`），
     * 所以默认按圆形裁剪；方形卡片触发时传自己的形状。
     */
    triggerShape: Shape = CircleShape,
    /**
     * 受控弹层模式：非 `null` 时只渲染弹层、不渲染 trigger 包装，由调用方持有开合状态并
     * 把本组件放在锚点位置（通常是按钮所在的 Box + `Modifier.matchParentSize()`）。
     * 用于「展开态还要驱动外部行为」的菜单：播放页自动隐藏控制栏、工具按钮高亮等。
     */
    embeddedExpanded: Boolean? = null,
    /** 受控模式下弹层请求关闭（含选中某项）时回调。 */
    onDismissRequest: () -> Unit = {},
    trigger: @Composable AppMenuTriggerScope.() -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val isOpen = embeddedExpanded ?: expanded
    val dismissMenu = {
        expanded = false
        onDismissRequest()
    }
    val scope = remember { AppMenuTriggerScopeImpl(Modifier) { expanded = true } }
    Box(modifier) {
        if (embeddedExpanded != null) {
            // 受控模式：弹层锚在调用方给定的位置，入口不包可点节点。
        } else if (anchor == AppMenuAnchor.Row) {
            Box(
                scope.modifier
                    .clipTriggerShape(triggerShape)
                    .clickable(enabled = enabled) { scope.open() }
                    .semantics { title?.let { text = AnnotatedString(it) } },
            ) { scope.trigger() }
        } else {
            // 按钮壳归顶栏：与同排 TopBarActionButton 共用尺寸、容器底色、液体玻璃与合并态，
            // 否则 ⋮ 会是整排里唯一一颗裸 IconButton。
            TopBarActionSurface(
                onClick = scope::open,
                modifier = scope.modifier,
                enabled = enabled,
            ) { scope.trigger() }
        }
        RoundDropdownMenu(
            expanded = isOpen && enabled,
            onDismissRequest = dismissMenu,
        ) { dismiss ->
            groups.forEachIndexed { groupIndex, group ->
                group.actions.forEachIndexed { actionIndex, action ->
                    if (group.dividerBeforeAt(actionIndex, groupIndex)) PillDivider()
                    RoundDropdownMenuItem(
                        text = action.label,
                        // destructive 必须落成文字色：本分支的 contentColor 同时染文字与 leadingIcon。
                        color = if (action.destructive) LegadoTheme.colorScheme.error
                        else Color.Unspecified,
                        enabled = action.enabled,
                        isSelected = action.selected || action.checked == true,
                        modifier = Modifier.semantics {
                            selected = action.selected || action.checked == true
                        },
                        leadingIcon = action.icon?.let { vector ->
                            { AppIcon(imageVector = vector, contentDescription = null) }
                        },
                        onClick = {
                            dismiss()
                            onAction(action.id)
                        },
                    )
                    // 没有级联弹层：子项平铺为缩进项，保证 ID 与回调不被静默丢弃。
                    action.children.forEach { child ->
                        RoundDropdownMenuItem(
                            text = child.label,
                            color = if (child.destructive) LegadoTheme.colorScheme.error
                            else Color.Unspecified,
                            enabled = child.enabled,
                            isSelected = child.selected || child.checked == true,
                            modifier = Modifier
                                .padding(start = 16.dp)
                                .semantics { selected = child.selected || child.checked == true },
                            onClick = {
                                dismiss()
                                onAction(child.id)
                            },
                        )
                    }
                }
            }
        }
    }
}
