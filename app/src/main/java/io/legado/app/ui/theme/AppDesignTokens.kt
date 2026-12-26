package io.legado.app.ui.theme

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 应用 UI 的统一视觉尺度。新增/调整界面时优先使用这里的值，
 * 避免各页面再次出现 4/12/16/28/32dp 混用。
 */
object AppDimens {
    val PageHorizontal = 16.dp
    val CardGap = 12.dp
    val CardPadding = 16.dp
    val GroupGap = 12.dp
    val GroupTitleBottom = 8.dp
    val RowMinHeight = 56.dp
    val IconSize = 22.dp
    val SmallIconSize = 20.dp
}

object AppShapes {
    val Small = 12.dp
    val Card = 16.dp
    val Sheet = 28.dp
}

object AppTypeSizes {
    val ScreenTitle = 22.sp
    val SectionTitle = 14.sp
    val Body = 16.sp
    val Caption = 12.sp
}