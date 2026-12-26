package io.legado.app.ui.widget.components.tabRow

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.fadingEdge
import io.legado.app.ui.widget.components.text.AppText

@Composable
fun AppTabRow(
    tabTitles: List<String>,
    selectedTabIndex: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    isScrollable: Boolean = true,
    horizontalPadding: Dp = 0.dp,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    val rowModifier = modifier.padding(horizontal = horizontalPadding)
    if (trailingAction == null) {
        AppTabRowContent(tabTitles, selectedTabIndex, onTabSelected, rowModifier, isScrollable)
    } else {
        Row(
            modifier = rowModifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppTabRowContent(tabTitles, selectedTabIndex, onTabSelected, Modifier.weight(1f), isScrollable)
            // Keep popup content in the same layout node as the trigger, outside the scroll/fade.
            Box { trailingAction() }
        }
    }
}

@Composable
private fun AppTabRowContent(
    tabTitles: List<String>,
    selectedTabIndex: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier,
    isScrollable: Boolean,
) {
    if (tabTitles.isEmpty()) return
    if (isScrollable) {
        val scrollState = rememberScrollState()
        PrimaryScrollableTabRow(
            selectedTabIndex = selectedTabIndex,
            scrollState = scrollState,
            edgePadding = 0.dp,
            divider = { },
            containerColor = Color.Transparent,
            minTabWidth = 0.dp,
            modifier = modifier.fadingEdge(scrollState, gradientWidth = 16.dp)
        ) {
            tabTitles.forEachIndexed { index, title ->
                AppTab(
                    selected = selectedTabIndex == index,
                    onClick = { onTabSelected(index) },
                    title = title
                )
            }
        }
    } else {
        PrimaryTabRow(
            selectedTabIndex = selectedTabIndex,
            divider = { },
            containerColor = Color.Transparent,
            modifier = modifier
        ) {
            tabTitles.forEachIndexed { index, title ->
                AppTab(
                    selected = selectedTabIndex == index,
                    onClick = { onTabSelected(index) },
                    title = title
                )
            }
        }
    }
}

@Composable
private fun AppTab(
    selected: Boolean,
    onClick: () -> Unit,
    title: String
) {
    Tab(
        selected = selected,
        onClick = onClick,
        text = {
            AppText(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = LegadoTheme.typography.labelLargeEmphasized,
                modifier = Modifier.padding(horizontal = 8.dp),
                color = if (selected) LegadoTheme.colorScheme.primary else LegadoTheme.colorScheme.onSurfaceVariant
            )
        }
    )
}
