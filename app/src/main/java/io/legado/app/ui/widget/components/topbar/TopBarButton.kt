package io.legado.app.ui.widget.components.topbar

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import io.legado.app.ui.widget.components.icon.AppIcons
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalAppUiConfiguration
import io.legado.app.ui.widget.components.button.series.AnimatedActionButtonCore
import io.legado.app.ui.widget.components.button.series.AnimatedIcon
import io.legado.app.ui.widget.components.button.series.MediumSeriesIconButtonSize
import io.legado.app.ui.widget.components.button.series.MediumSeriesIconSize
import io.legado.app.ui.widget.components.button.series.SeriesButton
import io.legado.app.ui.widget.components.button.series.SeriesIconButtonStyle
import io.legado.app.ui.widget.components.button.series.TopBarSeriesIconButtonSize
import io.legado.app.ui.widget.components.button.series.TopBarSeriesIconSize
import io.legado.app.ui.widget.components.icon.AppIcon

/** 顶栏按钮样式配置。 */
enum class TopBarButtonStyle(val storageValue: String) {
    Plain("plain"),
    Tonal("tonal"),
    Outlined("outlined"),
    SemiTransparent("glass"),
    LiquidGlass("liquid");

    companion object {
        fun fromStorage(value: String?): TopBarButtonStyle =
            entries.firstOrNull { it.storageValue == value } ?: Tonal
    }
}

/** M3 顶栏按钮是否共享一个容器。 */
internal val LocalTopBarMergeState = staticCompositionLocalOf { false }

@Composable
private fun currentTopBarButtonStyle(): TopBarButtonStyle =
    TopBarButtonStyle.fromStorage(LocalAppUiConfiguration.current.theme.topBarButtonStyle)

private val TopBarButtonStyle.seriesStyle: SeriesIconButtonStyle
    get() = when (this) {
        TopBarButtonStyle.Plain -> SeriesIconButtonStyle.Plain
        TopBarButtonStyle.Tonal, TopBarButtonStyle.SemiTransparent,
        TopBarButtonStyle.LiquidGlass -> SeriesIconButtonStyle.Tonal
        TopBarButtonStyle.Outlined -> SeriesIconButtonStyle.Outlined
    }

/** Plain 无容器背景，图标可以更大（40dp/24dp）；带容器/边框的样式用紧凑的 36dp/20dp。 */
private val TopBarButtonStyle.buttonSize: DpSize
    get() = when (this) {
        TopBarButtonStyle.Plain -> MediumSeriesIconButtonSize
        TopBarButtonStyle.Tonal, TopBarButtonStyle.Outlined, TopBarButtonStyle.SemiTransparent,
        TopBarButtonStyle.LiquidGlass ->
            TopBarSeriesIconButtonSize
    }

private val TopBarButtonStyle.iconSize: Dp
    get() = when (this) {
        TopBarButtonStyle.Plain -> MediumSeriesIconSize
        TopBarButtonStyle.Tonal, TopBarButtonStyle.Outlined, TopBarButtonStyle.SemiTransparent,
        TopBarButtonStyle.LiquidGlass ->
            TopBarSeriesIconSize
    }

/**
 * 顶栏 actions 槽按钮间距：Plain 无边框/容器，比带容器/边框的样式更紧凑，
 * 否则同样的间距会让裸图标显得更分散。
 */
private fun topBarActionSpacing(style: TopBarButtonStyle): Dp =
    if (style == TopBarButtonStyle.Plain) 4.dp else 8.dp

/** 合并模式下按钮左侧的竖向分隔线（首个按钮不画）。 */
@Composable
private fun Modifier.mergedDivider(): Modifier {
    var showDivider by remember { mutableStateOf(false) }
    val dividerColor = LegadoTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f)
    return onPlaced { coordinates ->
        showDivider = coordinates.positionInParent().x > 0f
    }.then(
        if (showDivider) {
            Modifier.drawBehind {
                drawLine(
                    color = dividerColor,
                    start = Offset(0f, size.height * 0.3f),
                    end = Offset(0f, size.height * 0.7f),
                    strokeWidth = 1.dp.toPx()
                )
            }
        } else {
            Modifier
        }
    )
}

/**
 * 顶栏 actions 的统一 Row。
 *
 * 开启「合并顶栏按钮」且样式为 Tonal/Outlined/半透明/液态玻璃时，把多个按钮的容器/边框
 * 融合成一个胶囊，按钮间用竖向分隔线隔开。
 * 单个按钮时胶囊自然退化为普通按钮。Plain 无容器，始终走普通间距 Row。
 */
@Composable
internal fun TopBarActionsRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val style = currentTopBarButtonStyle()
    val mergeEnabled = LocalAppUiConfiguration.current.theme.mergeTopBarActions
    val liquidGlassEnabled = style == TopBarButtonStyle.LiquidGlass &&
            topBarLiquidGlassEnabled()
    if (!mergeEnabled || style == TopBarButtonStyle.Plain) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(topBarActionSpacing(style)),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
        return
    }

    val capsuleShape = RoundedCornerShape(50)
    val capsuleBg = when (style) {
        TopBarButtonStyle.Tonal -> LegadoTheme.colorScheme.surfaceContainerLow
        TopBarButtonStyle.SemiTransparent, TopBarButtonStyle.LiquidGlass ->
            GlassTopAppBarDefaults.controlContainerColor()
        else -> Color.Transparent // Outlined
    }
    Box(
        modifier = modifier
            .height(TopBarSeriesIconButtonSize.height)
            .then(if (!liquidGlassEnabled) Modifier.clip(capsuleShape) else Modifier)
            .then(
                if (liquidGlassEnabled) {
                    Modifier.topBarLiquidGlass(capsuleShape)
                } else {
                    Modifier.background(capsuleBg, capsuleShape)
                }
            )
            .then(
                if (style == TopBarButtonStyle.Outlined) {
                    Modifier.border(1.dp, LegadoTheme.colorScheme.outlineVariant, capsuleShape)
                } else {
                    Modifier
                }
            )
    ) {
        CompositionLocalProvider(LocalTopBarMergeState provides true) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TopBarButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    imageVector: ImageVector = Icons.AutoMirrored.Filled.ArrowBack,
    contentDescription: String? = null,
    text: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    iconTint: Color = Color.Unspecified,
) {
    val style = currentTopBarButtonStyle()
    val isMerged = LocalTopBarMergeState.current
    val liquidGlassEnabled = style == TopBarButtonStyle.LiquidGlass &&
            topBarLiquidGlassEnabled()
    if (isMerged) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .size(style.buttonSize)
                .mergedDivider()
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = if (liquidGlassEnabled) null else LocalIndication.current,
                    role = Role.Button,
                    onLongClick = onLongClick,
                    onLongClickLabel = onLongClickLabel,
                    onClick = onClick
                )
        ) {
            if (text != null) {
                Text(
                    text = text,
                    color = LegadoTheme.colorScheme.onSurface,
                    style = LegadoTheme.typography.labelLarge,
                    maxLines = 1,
                )
            } else {
                AppIcon(
                    imageVector = imageVector,
                    contentDescription = contentDescription,
                    tint = LegadoTheme.colorScheme.onSurface,
                    modifier = Modifier.size(style.iconSize)
                )
            }
        }
    } else {
        val containerColor = when {
            liquidGlassEnabled -> Color.Transparent
            style == TopBarButtonStyle.SemiTransparent ||
                    style == TopBarButtonStyle.LiquidGlass ->
                GlassTopAppBarDefaults.controlContainerColor()

            else -> null
        }
        SeriesButton(
            onClick = onClick,
            onLongClick = onLongClick,
            onLongClickLabel = onLongClickLabel,
            modifier = if (liquidGlassEnabled) {
                modifier.topBarLiquidGlass(RoundedCornerShape(50))
            } else {
                modifier
            },
            enforceMinimumInteractiveSize = false,
            clipToShape = !liquidGlassEnabled,
            size = style.buttonSize,
            style = style.seriesStyle,
            contentColor = LegadoTheme.colorScheme.onSurface,
            containerColor = containerColor,
            indication = if (liquidGlassEnabled) null else LocalIndication.current
        ) { resolvedContentColor ->
            if (text != null) {
                Text(
                    text = text,
                    color = resolvedContentColor,
                    style = LegadoTheme.typography.labelLarge,
                    maxLines = 1,
                )
            } else {
                AppIcon(
                    imageVector = imageVector,
                    contentDescription = contentDescription,
                    tint = if (iconTint == Color.Unspecified) resolvedContentColor else iconTint,
                    modifier = Modifier.size(style.iconSize)
                )
            }
        }
    }
}

@Composable
fun TopBarNavigationButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    imageVector: ImageVector = AppIcons.Back,
    contentDescription: String? = stringResource(id = R.string.back)
) {
    TopBarButton(
        onClick = onClick,
        imageVector = imageVector,
        contentDescription = contentDescription,
        modifier = modifier.padding(horizontal = 12.dp),
    )
}

@Composable
fun TopBarActionButton(
    onClick: () -> Unit,
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    TopBarButton(
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = onLongClickLabel,
        imageVector = imageVector,
        contentDescription = contentDescription,
        modifier = modifier,
    )
}

@Composable
fun TopBarTextActionButton(
    onClick: () -> Unit,
    text: String,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    TopBarButton(
        onClick = onClick,
        text = text,
        contentDescription = contentDescription,
        modifier = modifier
    )
}

/**
 * 顶栏按钮壳的 slot 版：尺寸、容器底色、液体玻璃、合并态分隔线由这里决定，
 * 内容由调用方画。
 *
 * 给「按钮外观归顶栏、弹层归统一菜单入口」的场景用——例如 `AppActionMenu` 的 Icon 锚点，
 * 它自己画按钮时只能用裸 `IconButton`，和同排 [TopBarActionButton] 的样式、合并态都不一致。
 * 壳与 [TopBarActionButton] 共用同一套样式来源（[currentTopBarButtonStyle]、[mergedDivider]、
 * [topBarLiquidGlass]），因此外观逐项对齐。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TopBarActionSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    contentKey: Any? = null,
    content: @Composable () -> Unit,
) {
    // 与 TopBarActionButton 同一套 SeriesButton / 合并态。
    val style = currentTopBarButtonStyle()
    val isMerged = LocalTopBarMergeState.current
    val liquidGlassEnabled = style == TopBarButtonStyle.LiquidGlass &&
            topBarLiquidGlassEnabled()
    val descriptionModifier = modifier.semantics {
        if (contentDescription != null) this.contentDescription = contentDescription
    }
    if (isMerged) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = descriptionModifier
                .size(style.buttonSize)
                .mergedDivider()
                .combinedClickable(
                    enabled = enabled,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = if (liquidGlassEnabled) null else LocalIndication.current,
                    role = Role.Button,
                    onLongClick = onLongClick,
                    onLongClickLabel = onLongClickLabel,
                    onClick = onClick,
                )
        ) { content() }
    } else {
        val containerColor = when {
            liquidGlassEnabled -> Color.Transparent
            style == TopBarButtonStyle.SemiTransparent ||
                    style == TopBarButtonStyle.LiquidGlass ->
                GlassTopAppBarDefaults.controlContainerColor()

            else -> null
        }
        SeriesButton(
            onClick = onClick,
            onLongClick = onLongClick,
            onLongClickLabel = onLongClickLabel,
            enabled = enabled,
            modifier = if (liquidGlassEnabled) {
                descriptionModifier.topBarLiquidGlass(RoundedCornerShape(50))
            } else {
                descriptionModifier
            },
            enforceMinimumInteractiveSize = false,
            clipToShape = !liquidGlassEnabled,
            size = style.buttonSize,
            style = style.seriesStyle,
            contentColor = LegadoTheme.colorScheme.onSurface,
            containerColor = containerColor,
            indication = if (liquidGlassEnabled) null else LocalIndication.current
        ) { resolvedContentColor ->
            CompositionLocalProvider(LocalContentColor provides resolvedContentColor) {
                content()
            }
        }
    }
}

@Composable
fun TopBarAnimatedActionButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    iconChecked: ImageVector,
    iconUnchecked: ImageVector,
    activeText: String,
    inactiveText: String,
    modifier: Modifier = Modifier
) {
    val topBarStyle = currentTopBarButtonStyle()
    val isMerged = LocalTopBarMergeState.current
    val liquidGlassEnabled = topBarStyle == TopBarButtonStyle.LiquidGlass &&
            topBarLiquidGlassEnabled()
    val containerColor = if (
        !isMerged &&
        (topBarStyle == TopBarButtonStyle.SemiTransparent ||
                topBarStyle == TopBarButtonStyle.LiquidGlass)
    ) {
        if (liquidGlassEnabled) Color.Transparent
        else GlassTopAppBarDefaults.controlContainerColor()
    } else {
        null
    }
    AnimatedActionButtonCore(
        checked = checked,
        onCheckedChange = onCheckedChange,
        iconChecked = iconChecked,
        iconUnchecked = iconUnchecked,
        activeText = activeText,
        inactiveText = inactiveText,
        // 图标本身不携带语义（AnimatedIcon 的 contentDescription 为 null），
        // 名称与选中态必须落在按钮节点上，否则 TalkBack 会跳过这三个入口。
        modifier = modifier.height(36.dp).semantics {
            contentDescription = if (checked) activeText else inactiveText
            selected = checked
        },
        iconSize = 20.dp,
        textStyle = LegadoTheme.typography.labelMedium,
        textStartPadding = 8.dp,
        button = { buttonModifier, onToggle, content ->
            val dividerModifier = buttonModifier
                .then(if (isMerged) Modifier.mergedDivider() else Modifier)
            if (isMerged) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = dividerModifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = if (liquidGlassEnabled) null else LocalIndication.current,
                        role = Role.Button,
                        onClick = { onToggle(!checked) }
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 8.dp),
                        content = content
                    )
                }
            } else {
                SeriesButton(
                    onClick = { onToggle(!checked) },
                    modifier = if (liquidGlassEnabled) {
                        dividerModifier.topBarLiquidGlass(RoundedCornerShape(50))
                    } else dividerModifier,
                    enforceMinimumInteractiveSize = false,
                    clipToShape = !liquidGlassEnabled,
                    selected = checked,
                    style = topBarStyle.seriesStyle,
                    contentColor = LegadoTheme.colorScheme.onSurface,
                    containerColor = containerColor,
                    indication = if (liquidGlassEnabled) null else LocalIndication.current
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 8.dp),
                        content = content
                    )
                }
            }
        },
        icon = { imageVector, iconModifier, _ ->
            AnimatedContent(
                targetState = imageVector,
                label = "IconAnimation"
            ) { targetIcon ->
                AnimatedIcon(
                    modifier = iconModifier,
                    imageVector = targetIcon,
                    contentDescription = null
                )
            }
        },
        text = { label, textModifier, style, color ->
            Text(
                text = label,
                style = style,
                color = color ?: Color.Unspecified,
                modifier = textModifier,
                maxLines = 1,
                softWrap = false
            )
        }
    )
}
