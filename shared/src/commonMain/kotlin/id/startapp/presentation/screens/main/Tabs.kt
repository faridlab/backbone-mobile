package id.startapp.presentation.screens.main

import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import id.startapp.presentation.shell.LocalBrand
import id.startapp.presentation.shell.NavigationStyle
import id.startapp.presentation.shell.TabMark
import id.startapp.presentation.words.LocalWords
import kotlin.math.min

private val MARK_LENGTH = 24.dp
private val MARK_THICKNESS = 2.dp
private val BORDER = 1.dp

/** Above this the badge says only that there are more. */
private const val BADGE_MAX = 99
private const val TAB_LABEL_MAX_FONT_SCALE = 1.3f

@Composable
internal fun BottomBar(items: List<TabItem>, selected: MainComponent.Config, onSelect: (MainComponent.Config) -> Unit) {
    val style = LocalBrand.current.navigation()
    val defaults = NavigationBarItemDefaults.colors()
    val colors = NavigationBarItemDefaults.colors(
        selectedIconColor = style.selectedColor.takeOrElse { defaults.selectedIconColor },
        selectedTextColor = style.selectedColor.takeOrElse { defaults.selectedTextColor },
        unselectedIconColor = style.unselectedColor.takeOrElse { defaults.unselectedIconColor },
        unselectedTextColor = style.unselectedColor.takeOrElse { defaults.unselectedTextColor },
        indicatorColor = style.pillColor(defaults.selectedIndicatorColor),
    )
    val line = style.lineColor()
    // Below the bar's border, which would otherwise cover part of the line.
    val lineTop = if (style.borderColor == Color.Unspecified) 0.dp else BORDER
    NavigationBar(Modifier.borderAlong(style.borderColor, atTop = true)) {
        items.forEach { item ->
            val isSelected = item.config == selected
            NavigationBarItem(
                selected = isSelected,
                onClick = { onSelect(item.config) },
                modifier = if (isSelected) Modifier.markLine(line, atTop = true, top = lineTop) else Modifier,
                colors = colors,
                icon = { TabIcon(item, isSelected) },
                label = { TabLabel(item, style, isSelected) },
            )
        }
    }
}

@Composable
internal fun Rail(items: List<TabItem>, selected: MainComponent.Config, onSelect: (MainComponent.Config) -> Unit) {
    val style = LocalBrand.current.navigation()
    val defaults = NavigationRailItemDefaults.colors()
    val colors = NavigationRailItemDefaults.colors(
        selectedIconColor = style.selectedColor.takeOrElse { defaults.selectedIconColor },
        selectedTextColor = style.selectedColor.takeOrElse { defaults.selectedTextColor },
        unselectedIconColor = style.unselectedColor.takeOrElse { defaults.unselectedIconColor },
        unselectedTextColor = style.unselectedColor.takeOrElse { defaults.unselectedTextColor },
        indicatorColor = style.pillColor(defaults.selectedIndicatorColor),
    )
    val line = style.lineColor()
    NavigationRail(
        modifier = Modifier.borderAlong(style.borderColor, atTop = false),
        header = style.railHeader?.let { header -> { header() } },
    ) {
        items.forEach { item ->
            val isSelected = item.config == selected
            NavigationRailItem(
                selected = isSelected,
                onClick = { onSelect(item.config) },
                modifier = if (isSelected) Modifier.markLine(line, atTop = false) else Modifier,
                colors = colors,
                icon = { TabIcon(item, isSelected) },
                label = { TabLabel(item, style, isSelected) },
            )
        }
    }
}

private fun NavigationStyle.pillColor(own: Color): Color =
    if (mark == TabMark.Pill) markColor.takeOrElse { own } else Color.Transparent

@Composable
private fun NavigationStyle.lineColor(): Color =
    if (mark == TabMark.Line) markColor.takeOrElse { MaterialTheme.colorScheme.primary } else Color.Unspecified

/** A short line in the middle of the top edge, or of the leading edge. */
private fun Modifier.markLine(color: Color, atTop: Boolean, top: Dp = 0.dp): Modifier {
    if (color == Color.Unspecified) return this
    return drawWithContent {
        drawContent()
        val length = MARK_LENGTH.toPx()
        val thickness = MARK_THICKNESS.toPx()
        val leading = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - thickness
        drawRoundRect(
            color = color,
            topLeft = if (atTop) Offset((size.width - length) / 2, top.toPx()) else Offset(leading, (size.height - length) / 2),
            size = if (atTop) Size(length, thickness) else Size(thickness, length),
            cornerRadius = CornerRadius(thickness / 2),
        )
    }
}

/** A hairline along the top edge, or along the trailing edge. */
private fun Modifier.borderAlong(color: Color, atTop: Boolean): Modifier {
    if (color == Color.Unspecified) return this
    return drawWithContent {
        drawContent()
        val thickness = BORDER.toPx()
        val trailing = if (layoutDirection == LayoutDirection.Ltr) size.width - thickness else 0f
        drawRect(
            color = color,
            topLeft = if (atTop) Offset.Zero else Offset(trailing, 0f),
            size = if (atTop) Size(size.width, thickness) else Size(thickness, size.height),
        )
    }
}

@Composable
private fun TabLabel(item: TabItem, style: NavigationStyle, isSelected: Boolean) {
    val text = LocalWords.current(item.label)
    val own = if (isSelected) style.selectedLabel else style.label
    val density = LocalDensity.current
    // A bar item has no room to grow: at large text sizes the label stops growing and keeps one line,
    // as the platforms' own bars do. Screen readers still get the whole word.
    val capped = Density(density.density, min(density.fontScale, TAB_LABEL_MAX_FONT_SCALE))
    CompositionLocalProvider(LocalDensity provides capped) {
        Text(text, style = own ?: LocalTextStyle.current, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// The label names each item for screen readers; the icon adds only what its badge counts.
@Composable
private fun TabIcon(item: TabItem, isSelected: Boolean) {
    val icon = if (isSelected) item.selectedIcon else item.icon
    if (item.count <= 0L) {
        Icon(icon, contentDescription = null)
        return
    }
    val spoken = LocalWords.current(item.countKey, count = item.count)
    val shown = if (item.count > BADGE_MAX) "$BADGE_MAX+" else item.count.toString()
    // The spoken label has the number already.
    BadgedBox(badge = { Badge(Modifier.clearAndSetSemantics {}) { Text(shown) } }) {
        Icon(icon, contentDescription = spoken)
    }
}
