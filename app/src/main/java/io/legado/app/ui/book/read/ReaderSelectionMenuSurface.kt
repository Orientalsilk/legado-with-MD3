package io.legado.app.ui.book.read

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.card.NormalCard

@Composable
internal fun ReaderSelectionMenuSurface(
    modifier: Modifier,
    cornerRadius: Dp,
    elevation: Dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    NormalCard(
        modifier = modifier,
        cornerRadius = cornerRadius,
        elevation = elevation,
        containerColor = LegadoTheme.colorScheme.surfaceBright,
        content = content,
    )
}
