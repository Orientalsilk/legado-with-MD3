package io.legado.app.ui.widget.components.tabRow

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import io.legado.app.ui.widget.components.button.series.SmallOutlinedButton
import io.legado.app.ui.widget.components.button.series.SmallToggleButton

@Composable
fun AppTabRowIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    checked: Boolean? = null,
) {
    val buttonModifier = modifier.semantics {
        if (checked != null) selected = checked
    }
    if (checked == null) {
        SmallOutlinedButton(onClick, buttonModifier, icon = icon, contentDescription = contentDescription)
    } else {
        SmallToggleButton(checked, { onClick() }, buttonModifier, icon = icon, contentDescription = contentDescription)
    }
}
