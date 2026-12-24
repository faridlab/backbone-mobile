package id.startapp.presentation.ui.layout

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How wide the window is. It is the window that counts, not the kind of device, so that a split
 * screen or a resized window follows the same rules.
 */
enum class WindowWidthClass {
    /** Below 600dp: phones held upright. */
    Compact,

    /** From 600dp to below 840dp: phones held sideways, small tablets, split screens. */
    Medium,

    /** From 840dp: tablets held sideways and larger. */
    Expanded,
    ;

    companion object {
        val MEDIUM_MIN_WIDTH: Dp = 600.dp
        val EXPANDED_MIN_WIDTH: Dp = 840.dp

        fun of(width: Dp): WindowWidthClass = when {
            width < MEDIUM_MIN_WIDTH -> Compact
            width < EXPANDED_MIN_WIDTH -> Medium
            else -> Expanded
        }
    }
}

/** The class of the window this is composed in. */
@Composable
fun currentWindowWidthClass(): WindowWidthClass {
    val width = LocalWindowInfo.current.containerSize.width
    return WindowWidthClass.of(with(LocalDensity.current) { width.toDp() })
}
