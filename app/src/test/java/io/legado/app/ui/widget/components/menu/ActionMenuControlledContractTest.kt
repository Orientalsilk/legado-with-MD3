package io.legado.app.ui.widget.components.menu

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.legado.app.domain.model.settings.AppShellSettings
import io.legado.app.domain.model.settings.AppUiConfiguration
import io.legado.app.ui.theme.AppTheme
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import splitties.init.injectAsAppCtx

/**
 * [AppActionMenu] 受控弹层模式契约。
 *
 * 与 [AppChoiceDropdown] 的 `embeddedExpanded` 同语义：调用方持有开合状态、自己渲染触发按钮，
 * 入口只把弹层挂在调用方给的容器上。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w398dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ActionMenuControlledContractTest {
    @get:Rule val compose = createComposeRule()

    private val groups = persistentListOf(
        AppActionGroup(
            id = "plain_group",
            actions = persistentListOf(
                AppAction("alpha", "Alpha"),
                AppAction("beta", "Beta"),
            ),
        ),
    )

    private fun showControlledMenu(engine: String, onAction: (String) -> Unit) {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
        compose.setContent {
            var expanded by remember { mutableStateOf(false) }
            AppTheme(AppUiConfiguration(appShell = AppShellSettings(composeEngine = engine))) {
                Box {
                    Button(onClick = { expanded = true }) { Text("Toggle") }
                    Text(if (expanded) STATE_OPEN else STATE_CLOSED)
                    AppActionMenu(
                        groups = groups,
                        onAction = onAction,
                        modifier = Modifier.matchParentSize(),
                        embeddedExpanded = expanded,
                        onDismissRequest = { expanded = false },
                        trigger = { Text(TRIGGER_TEXT) },
                    )
                }
            }
        }
    }

    /** 受控模式不渲染 trigger 槽、也不包可点节点：可点节点只有调用方那颗按钮。 */
    @Test
    fun controlledModeDoesNotRenderTriggerOrClickableWrapper() {
        showControlledMenu("material") {}
        compose.onNodeWithText(TRIGGER_TEXT, useUnmergedTree = true).assertDoesNotExist()
        compose.onAllNodes(hasClickAction(), useUnmergedTree = true).assertCountEquals(1)
    }

    /** 调用方置 true 就能开弹层；选中后经 onDismissRequest 把状态收回去。 */
    private fun assertControlledSelectionCommitsAndDismisses(engine: String) {
        var selected: String? = null
        showControlledMenu(engine) { selected = it }
        compose.onNodeWithText("Toggle", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Beta", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals("$engine 未回传稳定 ID", "beta", selected)
        compose.onNodeWithText(STATE_CLOSED, useUnmergedTree = true).assertExists()
    }

    @Test
    fun materialControlledSelectionCommitsAndDismisses() =
        assertControlledSelectionCommitsAndDismisses("material")

    @Test
    fun miuixControlledSelectionCommitsAndDismisses() =
        assertControlledSelectionCommitsAndDismisses("miuix")

    @Test
    fun mochiControlledSelectionCommitsAndDismisses() =
        assertControlledSelectionCommitsAndDismisses("mochi")

    /** 同语义的 [AppChoiceDropdown] 受控模式也必须能靠 onDismissRequest 收口。 */
    private fun assertControlledChoiceDismisses(engine: String) {
        var selected: String? = null
        RuntimeEnvironment.getApplication().injectAsAppCtx()
        compose.setContent {
            var expanded by remember { mutableStateOf(true) }
            AppTheme(AppUiConfiguration(appShell = AppShellSettings(composeEngine = engine))) {
                Box {
                    AppChoiceDropdown(
                        options = persistentListOf(
                            AppChoiceOption("alpha", "Alpha"),
                            AppChoiceOption("beta", "Beta"),
                        ),
                        selectedId = "alpha",
                        onSelect = { selected = it },
                        title = "Choice",
                        modifier = Modifier.matchParentSize(),
                        embeddedExpanded = expanded,
                        onDismissRequest = { expanded = false },
                    )
                    Text(if (expanded) STATE_OPEN else STATE_CLOSED)
                }
            }
        }
        compose.onNodeWithText("Beta", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals("$engine 未回传所选 ID", "beta", selected)
        compose.onNodeWithText(STATE_CLOSED, useUnmergedTree = true).assertExists()
    }

    @Test
    fun materialControlledChoiceDismisses() = assertControlledChoiceDismisses("material")

    @Test
    fun miuixControlledChoiceDismisses() = assertControlledChoiceDismisses("miuix")

    @Test
    fun mochiControlledChoiceDismisses() = assertControlledChoiceDismisses("mochi")

    private companion object {
        const val STATE_OPEN = "STATE_OPEN"
        const val STATE_CLOSED = "STATE_CLOSED"
        const val TRIGGER_TEXT = "ENTRY_TRIGGER_SHOULD_NOT_RENDER"
    }
}
