package io.legado.app.ui.widget.components.button

import androidx.compose.material3.AssistChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow

@Composable
fun ActionChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
            AssistChip(
            onClick = onClick,
            modifier = modifier,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
}
