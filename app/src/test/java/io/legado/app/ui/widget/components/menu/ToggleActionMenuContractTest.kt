package io.legado.app.ui.widget.components.menu

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第七轮：「命令 + 独立开关」菜单迁移契约。
 *
 * 三处旧实现都是
 * `Box { MediumTonalButton(MoreVert); RoundDropdownMenu { ... isSelected = 开关态 ... } }`，
 * 开关项点击取反后 `dismiss()`，对应 [AppAction.checked]（独立勾选），
 * **不是** [AppChoiceDropdown] 的 `selectedId` 单选。
 *
 * 静态契约只保证结构与 ID 一致性，**不证明副作用、弹层定位或真机外观**。
 */
class ToggleActionMenuContractTest {

    @Test
    fun materialLegacyActionsMapCheckedToSelection() {
        val source = sourceOf(APP_ACTION_MENU)
        assertTrue(
            "入口未把 checked 映射到 isSelected，开关勾选态会丢失",
            source.contains("isSelected = action.selected || action.checked == true"),
        )
        assertTrue(
            "入口未把 checked 映射到 semantics.selected",
            source.contains("selected = action.selected || action.checked == true"),
        )
        assertTrue(
            "入口的子项未把 checked 映射到 isSelected",
            source.contains("isSelected = child.selected || child.checked == true"),
        )
        assertTrue(
            "入口的子项未把 checked 映射到 semantics.selected",
            source.contains("selected = child.selected || child.checked == true"),
        )
    }

    @Test
    fun migratedToggleMenusUseDeclarativeEntrypoint() {
        TARGETS.forEach { target ->
            val source = sourceOf(target.path)
            val slice = source.substringAfter("startAction = {").substringBefore("endAction = {")
            assertFalse(
                "${target.path} 仍手画 RoundDropdownMenu",
                slice.contains("RoundDropdownMenu("),
            )
            assertFalse(
                "${target.path} 仍自带菜单开合状态",
                listOf("showOptionsMenu", "menuExpanded", "expanded =").any { slice.contains(it) },
            )
            assertTrue("${target.path} 缺少 AppActionMenu", slice.contains("AppActionMenu("))
            assertTrue(
                "${target.path} 未用 AppAction.checked 表达独立开关",
                slice.contains("checked = "),
            )
            assertTrue("${target.path} 缺少纯展示 trigger", slice.contains("AppIcon("))
            assertFalse(
                "${target.path} 仍残留局部开合状态 ${target.localState}",
                source.contains(target.localState),
            )
        }
    }

    @Test
    fun everyToggleActionHasDispatchBranch() {
        ACTIONS.forEach { (path, ids) ->
            val source = sourceOf(path)
            ids.forEach { id ->
                assertTrue("$path 未声明 $id", source.contains("\"$id\""))
                assertTrue("$path 缺少 $id 的分派分支", source.contains("\"$id\" ->"))
            }
        }
    }

    private fun sourceOf(path: String): String {
        var directory: File? = File("").absoluteFile
        while (directory != null) {
            val candidate = File(directory, "app/src/main/java/$path")
            if (candidate.isFile) return candidate.readText()
            directory = directory.parentFile
        }
        error("从 ${File("").absolutePath} 向上找不到 $path")
    }

    private data class Target(val path: String, val localState: String)

    private companion object {
        const val APP_ACTION_MENU = "io/legado/app/ui/widget/components/menu/AppActionMenu.kt"
        const val CONTENT_EDIT = "io/legado/app/ui/book/read/sheet/ContentEditSheet.kt"
        const val CHANGE_CHAPTER_SOURCE =
            "io/legado/app/ui/book/read/sheet/ChangeChapterSourceSheet.kt"
        const val CHANGE_SOURCE =
            "io/legado/app/ui/widget/components/changeSource/ChangeSourceSheet.kt"

        val TARGETS = listOf(
            Target(CONTENT_EDIT, "menuExpanded"),
            Target(CHANGE_CHAPTER_SOURCE, "showOptionsMenu"),
            Target(CHANGE_SOURCE, "showOptionsMenu"),
        )

        val ACTIONS = mapOf(
            CONTENT_EDIT to listOf("reset_content", "body_only"),
            CHANGE_CHAPTER_SOURCE to
                listOf("check_author", "load_info", "load_toc", "load_word_count"),
            CHANGE_SOURCE to
                listOf("check_author", "load_info", "load_toc", "load_word_count", "open_source_manage"),
        )
    }
}
