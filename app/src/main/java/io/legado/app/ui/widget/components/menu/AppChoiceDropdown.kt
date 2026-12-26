package io.legado.app.ui.widget.components.menu

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import io.legado.app.ui.widget.components.divider.PillDivider
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenu
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenuItem
import kotlinx.collections.immutable.ImmutableList

/**
 * 单选菜单的统一入口：业务只提供选项、当前选中 [selectedId] 与稳定 ID 回调 [onSelect]。
 *
 * [trigger] 是纯展示内容（见 [AppMenuTriggerScope]），由入口包装成唯一可点控件，
 * 并在包装节点上声明 [title] 的文本语义，保证按钮有稳定的无障碍名称。
 * 弹层复用 [RoundDropdownMenu]，容器圆角、容器色和条目间距与 [AppActionMenu] 一致。
 *
 * [anchor] 与 [AppActionMenu] 同口径：`Icon`（顶栏 / 工具条图标）由入口提供 `IconButton` 壳，
 * trigger 只画内容；`Row` 形态把触发内容包进唯一的可点节点。
 */
@Composable
fun AppChoiceDropdown(
    options: ImmutableList<AppChoiceOption>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
    /** 当前设备/产物不提供的档位：仍列出但不可选中。 */
    unavailableIds: Set<String> = emptySet(),
    onUnavailableSelected: ((String) -> Unit)? = null,
    /** 保留参数以兼容调用方；统一 Material 弹层下无引擎差异。 */
    commitAfterDismiss: Boolean = false,
    /** 保留参数以兼容调用方；统一 Material 弹层下无引擎差异。 */
    compact: Boolean = false,
    /**
     * [trigger] 自己画圆角容器（方卡、胶囊按钮）时传入它的形状。
     *
     * 入口包的那层唯一可点节点默认是矩形，M3 的水波纹会从四个圆角溢出去；传入形状后
     * 波纹按同一形状裁剪。`null` = 触发内容没有可见容器（图标按钮等），保持矩形。
     */
    triggerShape: Shape? = null,
    /** 顶栏 / 工具条图标形态。 */
    anchor: AppMenuAnchor = AppMenuAnchor.Row,
    /**
     * 受控弹层模式：非 `null` 时只渲染弹层、不渲染 trigger 包装，由调用方把本组件放在锚点位置
     * （例如设置行右侧的取值区）。
     */
    embeddedExpanded: Boolean? = null,
    /** 受控模式下弹层请求关闭时回调。 */
    onDismissRequest: () -> Unit = {},
    trigger: @Composable AppMenuTriggerScope.() -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    val isOpen = embeddedExpanded ?: expanded
    val scope = remember { AppMenuTriggerScopeImpl(Modifier) { expanded = true } }
    Box(modifier) {
        if (embeddedExpanded != null) {
            // 受控模式：弹层锚在调用方给定的位置，入口不包可点节点。
        } else if (anchor == AppMenuAnchor.Icon) {
            // 与 `AppActionMenu` 同形：图标按钮由入口提供，trigger 只画内容。
            IconButton(
                onClick = scope::open,
                enabled = enabled,
                modifier = scope.modifier,
            ) { scope.trigger() }
        } else {
            Box(
                scope.modifier
                    .clipTriggerShape(triggerShape)
                    .clickable(enabled = enabled) { scope.open() }
                    .semantics { text = AnnotatedString(title) },
            ) { scope.trigger() }
        }
        RoundDropdownMenu(
            expanded = isOpen && enabled,
            onDismissRequest = {
                expanded = false
                onDismissRequest()
            },
        ) { _ ->
            options.forEach { option ->
                if (option.dividerBefore) PillDivider()
                val blocked = option.id in unavailableIds && onUnavailableSelected == null
                RoundDropdownMenuItem(
                    text = option.label,
                    enabled = option.enabled && !blocked,
                    isSelected = option.id == selectedId,
                    onClick = {
                        expanded = false
                        // M3 的 DropdownMenu 不会在选中后自动回调 onDismissRequest；
                        // 受控模式下只改内部 expanded 关不掉，必须显式通知调用方。
                        if (embeddedExpanded != null) onDismissRequest()
                        if (option.id in unavailableIds) {
                            onUnavailableSelected?.invoke(option.id)
                        } else {
                            onSelect(option.id)
                        }
                    },
                )
            }
        }
    }
}
