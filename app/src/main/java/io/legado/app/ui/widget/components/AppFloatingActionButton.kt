package io.legado.app.ui.widget.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.ProvideAppDensity
import io.legado.app.ui.widget.components.text.AppText

/**
 * 浮动操作按钮。
 *
 * [containerColor] / [contentColor] 为 null 时用 `primaryContainer` + `primary` 默认配色。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tooltipText: String? = null,
    icon: ImageVector? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    content: (@Composable () -> Unit)? = null
) {
    val tooltip = tooltipText
    val fabContent: @Composable () -> Unit = {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = tooltipText,
            )
        } else {
            content?.invoke()
        }
    }
    if (tooltip != null) {
        Box(modifier = modifier) {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                    TooltipAnchorPosition.Above
                ),
                tooltip = {
                    ProvideAppDensity {
                        PlainTooltip(
                            containerColor = LegadoTheme.colorScheme.surfaceContainerLow,
                            contentColor = LegadoTheme.colorScheme.onSurface,
                        ) { AppText(tooltip) }
                    }
                },
                state = rememberTooltipState(),
            ) {
                MaterialFloatingActionButton(
                    modifier = Modifier,
                    onClick = onClick,
                    containerColor = containerColor ?: LegadoTheme.colorScheme.primaryContainer,
                    contentColor = contentColor ?: LegadoTheme.colorScheme.primary,
                    content = fabContent,
                )
            }
        }
    } else {
        MaterialFloatingActionButton(
            modifier = modifier,
            onClick = onClick,
            containerColor = containerColor ?: LegadoTheme.colorScheme.primaryContainer,
            contentColor = contentColor ?: LegadoTheme.colorScheme.primary,
            content = fabContent,
        )
    }
}

@Composable
private fun MaterialFloatingActionButton(
    modifier: Modifier,
    onClick: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    content: @Composable () -> Unit,
) {
    FloatingActionButton(
        onClick = onClick,
        modifier = modifier,
        containerColor = containerColor,
        contentColor = contentColor,
        content = content,
    )
}

data class FabMenuItem(
    val icon: ImageVector,
    val label: String,
    val action: () -> Unit
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AppFloatingActionButtonMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    items: List<FabMenuItem>,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    focusRequester: FocusRequester = remember { FocusRequester() }
) {
    FloatingActionButtonMenu(
        modifier = modifier,
        expanded = expanded,
        button = {
            ToggleFloatingActionButton(
                modifier = Modifier
                    .animateFloatingActionButton(
                        visible = visible,
                        alignment = Alignment.BottomEnd,
                    )
                    .focusRequester(focusRequester),
                checked = expanded,
                onCheckedChange = { onExpandedChange(!expanded) },
            ) {
                val imageVector by remember {
                    derivedStateOf {
                        if (checkedProgress > 0.5f) Icons.Filled.Close
                        else Icons.AutoMirrored.Filled.MenuOpen
                    }
                }
                Icon(
                    imageVector = imageVector,
                    contentDescription = stringResource(R.string.menu),
                    modifier = Modifier.animateIcon({ checkedProgress }),
                )
            }
        }
    ) {
        items.forEach { (icon, label, action) ->
            FloatingActionButtonMenuItem(
                onClick = {
                    action()
                    onExpandedChange(false)
                },
                icon = { Icon(icon, contentDescription = null) },
                text = { Text(text = label) }
            )
        }
    }
}
