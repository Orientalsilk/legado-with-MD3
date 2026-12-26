package io.legado.app.ui.widget.components.settingItem

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.SplicedColumnDivider
import io.legado.app.ui.widget.components.menu.AppChoiceOption
import kotlinx.collections.immutable.toImmutableList

@Composable
fun DropdownListSettingItem(
    title: String,
    selectedValue: String,
    displayEntries: Array<String>,
    entryValues: Array<String>,
    description: String? = null,
    imageVector: ImageVector? = null,
    enabled: Boolean = true,
    /**
     * 当前设备或产物不提供的档位：仍然列出，但不可选中。
     * 调用方负责在显示名里标出来源（例如"（漫画增强版）"）。
     */
    unavailableValues: Set<String> = emptySet(),
    /** 点到本产物不提供的档位时的反馈；不提供则静默忽略。 */
    onUnavailableSelected: ((String) -> Unit)? = null,
    /**
     * 选中后等弹层收起再回调。切换根主题这类会立刻重建 composition 的操作必须开启：
     * Mochi 的浮层挂在 DecorView 上，测量期间摘除子视图会出问题。默认 false。
     * Miuix 原生 spinner / 无 popup host 的 tiny 分支不涉及 DecorView 浮层，忽略此参数。
     */
    commitAfterDismiss: Boolean = false,
    onValueChange: (String) -> Unit
) {
    SplicedColumnDivider()

    
        val currentEntry =
            displayEntries.getOrNull(entryValues.indexOf(selectedValue)) ?: selectedValue

        SettingItem(
            title = title,
            description = description,
            option = currentEntry,
            imageVector = imageVector,
            enabled = enabled,
            onClick = { },
            choiceOptions = remember(displayEntries, entryValues) {
                displayEntries.mapIndexed { index, display ->
                    AppChoiceOption(id = entryValues[index], label = display)
                }.toImmutableList()
            },
            choiceSelectedId = selectedValue,
            onChoiceSelect = onValueChange,
            // 视觉上灰掉，但仍可点击：点了给出「为什么用不了」，比无声无息更好。
            choiceUnavailableIds = unavailableValues,
            onChoiceUnavailableSelected = onUnavailableSelected,
            choiceCommitAfterDismiss = commitAfterDismiss,
        )
}
