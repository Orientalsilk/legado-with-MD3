package io.legado.app.ui.widget.components.icon

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LocationSearching
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.RssFeed
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import io.legado.app.ui.main.MainDestination

/**
 * 应用图标出口。应用已固定为单一 Material 3 主题，图标统一使用 Material Icons，不再按引擎分叉。
 */
object AppIcons {

    /** 行首图标（菜单项、设置项），Material 主题下始终保留。 */
    @Composable
    fun leadingOrNull(icon: ImageVector): ImageVector? = icon

    val Search: ImageVector
        @Composable
        get() = Icons.Default.Search

    val MoreVert: ImageVector
        @Composable
        get() = Icons.Default.MoreVert

    val Edit: ImageVector
        @Composable
        get() = Icons.Default.Edit

    val Delete: ImageVector
        @Composable
        get() = Icons.Default.Delete

    val Close: ImageVector
        @Composable
        get() = Icons.Default.Clear

    val Back: ImageVector
        @Composable
        get() = Icons.AutoMirrored.Filled.ArrowBack

    val Filter: ImageVector
        @Composable
        get() = Icons.Outlined.FilterAlt

    val Settings: ImageVector
        @Composable
        get() = Icons.Default.Settings

    val BugReport: ImageVector
        @Composable
        get() = Icons.Default.BugReport

    // 精确/非精确搜索是一对开关图标，保持 Material 图标成对切换
    val PrecisionSearch: ImageVector
        @Composable
        get() = Icons.Default.MyLocation

    val UnPrecisionSearch: ImageVector
        @Composable
        get() = Icons.Default.LocationSearching

    val History: ImageVector
        @Composable
        get() = Icons.Default.History

    val Replay: ImageVector
        @Composable
        get() = Icons.Default.Replay

    val MoreCircle: ImageVector
        @Composable
        get() = Icons.Default.MoreHoriz

    val Check: ImageVector
        @Composable
        get() = Icons.Default.Check

    val Add: ImageVector
        @Composable
        get() = Icons.Default.Add

    val Info: ImageVector
        @Composable
        get() = Icons.Outlined.Info

    val Group: ImageVector
        @Composable
        get() = Icons.Outlined.Sell

    // ————————————— 播放器专用图标 —————————————

    val Previous: ImageVector
        @Composable
        get() = Icons.Default.SkipPrevious

    val Next: ImageVector
        @Composable
        get() = Icons.Default.SkipNext

    val Speed: ImageVector
        @Composable
        get() = Icons.Default.Speed

    val Episodes: ImageVector
        @Composable
        get() = Icons.AutoMirrored.Filled.List

    val Fullscreen: ImageVector
        @Composable
        get() = Icons.Default.Fullscreen

    val FullscreenExit: ImageVector
        @Composable
        get() = Icons.Default.FullscreenExit

    val PictureInPicture: ImageVector
        @Composable
        get() = Icons.Default.PictureInPictureAlt

    val MiniWindow: ImageVector
        @Composable
        get() = Icons.Default.OpenInNew

    val ExpandMore: ImageVector
        @Composable
        get() = Icons.Default.KeyboardArrowDown

    @Composable
    fun mainDestination(destination: MainDestination, selected: Boolean): ImageVector {
        return when (destination) {
            MainDestination.Home -> if (selected) Icons.Default.Home else Icons.Outlined.Home
            MainDestination.Bookshelf -> if (selected) {
                Icons.AutoMirrored.Filled.LibraryBooks
            } else {
                Icons.AutoMirrored.Outlined.LibraryBooks
            }

            MainDestination.Explore -> if (selected) Icons.Default.Explore else Icons.Outlined.Explore
            MainDestination.Rss -> if (selected) Icons.Default.RssFeed else Icons.Outlined.RssFeed
            MainDestination.My -> if (selected) Icons.Default.Person else Icons.Outlined.Person
        }
    }
}
