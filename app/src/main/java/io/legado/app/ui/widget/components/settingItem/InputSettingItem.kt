package io.legado.app.ui.widget.components.settingItem

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.theme.AppShapes
import io.legado.app.ui.widget.components.SplicedColumnDivider
import io.legado.app.ui.widget.components.button.ConfirmDismissButtonsRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InputSettingItem(
    title: String,
    value: String,
    defaultValue: String? = "",
    description: String? = null,
    placeholder: String? = null,
    onConfirm: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val state = rememberTextFieldState(initialText = value)

    LaunchedEffect(expanded) {
        if (expanded) {
            state.edit {
                replace(0, length, value)
            }
        }
    }

    SplicedColumnDivider()

    SettingItem(
        title = title,
        description = description,
        option = value,
        expanded = expanded,
        onExpandChange = { expanded = it },
        expandContent = {
            // 展开输入区用 M3 描边输入框，替代默认填充灰底，和纸墨分组卡片保持同一层级。
            OutlinedTextField(
                state = state,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(title) },
                placeholder = placeholder?.let { hint -> { Text(hint) } },
                shape = RoundedCornerShape(AppShapes.Small),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                ),
                onKeyboardAction = {
                    onConfirm(state.text.toString())
                    expanded = false
                }
            )

            ConfirmDismissButtonsRow(
                modifier = Modifier.padding(top = 12.dp),
                onDismiss = {
                    state.edit { replace(0, length, defaultValue.toString()) }
                },
                onConfirm = {
                    onConfirm(state.text.toString())
                    expanded = false
                },
                dismissText = stringResource(R.string.text_default),
                confirmText = stringResource(R.string.confirm)
            )
        }
    )
}