package io.legado.app.ui.widget.components.menu

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.legado.app.domain.model.settings.AppShellSettings
import io.legado.app.domain.model.settings.AppUiConfiguration
import io.legado.app.ui.theme.AppTheme
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.icon.AppIcons
import kotlinx.collections.immutable.ImmutableList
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
 * 子菜单（[AppAction.children]）回调契约：点叶子项必须回传**子项的稳定 ID**，
 * 不能回传父项 ID，也不能静默丢子项。
 *
 * 覆盖分工：
 * - Material（平铺）与 Miuix（Cascading）：`AppMenuDividerContractTest` 已有行为用例。
 * - 统一入口下子项平铺可见，本文件直接点叶子项验证子项 ID 回传。
 * - 「选完由入口自己收起」：Material / Miuix 单层菜单的关闭所有权用例
 *   （业务侧不持 `expanded`，无需也不会漏关）。
 *
 * 所有用例只跑 JVM / Robolectric：**不证明**真机二级菜单动画、触点位置与 TalkBack 顺序。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w398dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class MenuChildrenCallbackContractTest {
    @get:Rule val compose = createComposeRule()

    private val plainGroups = persistentListOf(
        AppActionGroup(
            id = "plain_group",
            actions = persistentListOf(
                AppAction("alpha", "Alpha"),
                AppAction("beta", "Beta"),
            ),
        ),
    )

    private val childGroups = persistentListOf(
        AppActionGroup(
            id = "share_group",
            actions = persistentListOf(
                AppAction(
                    id = "share",
                    label = "Share",
                    children = persistentListOf(
                        AppAction("share_link", "Copy link"),
                        AppAction("share_file", "Send file"),
                    ),
                ),
            ),
        ),
    )

    private fun showActionMenu(
        engine: String,
        groups: ImmutableList<AppActionGroup> = childGroups,
        onAction: (String) -> Unit,
    ) {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
        compose.setContent {
            AppTheme(AppUiConfiguration(appShell = AppShellSettings(composeEngine = engine))) {
                AppActionMenu(groups = groups, onAction = onAction) {
                    AppIcon(
                        imageVector = AppIcons.MoreVert,
                        contentDescription = "More",
                        modifier = this.modifier,
                    )
                }
            }
        }
    }

    private fun openMenu(engine: String) {
        val trigger = compose.onNode(hasClickAction(), useUnmergedTree = true)
        trigger.performClick()
        compose.waitForIdle()
    }

    @Test
    fun childClickCommitsChildIdAndClosesMenu() {
        var selected: String? = null
        showActionMenu("material") { selected = it }
        openMenu("material")
        // 子项在统一入口里平铺可见，直接点叶子项回传子项 ID。
        compose.onNodeWithText("Copy link", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals("子项应回传自己的稳定 ID", "share_link", selected)
        // 关闭所有权：入口自己收起，业务侧没有 expanded 可漏关。
        compose.onNodeWithText("Copy link", useUnmergedTree = true).assertDoesNotExist()
    }

    /**
     * 关闭所有权：选完由入口自己收起，业务侧不持 `expanded`。
     */
    private fun assertMenuClosesAfterSelection(engine: String) {
        var selected: String? = null
        showActionMenu(engine, plainGroups) { selected = it }
        openMenu(engine)
        compose.onNodeWithText("Beta", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals("beta", selected)
        compose.onNodeWithText("Beta", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun materialMenuClosesItselfAfterSelection() = assertMenuClosesAfterSelection("material")

    @Test
    fun miuixMenuClosesItselfAfterSelection() = assertMenuClosesAfterSelection("miuix")
}
