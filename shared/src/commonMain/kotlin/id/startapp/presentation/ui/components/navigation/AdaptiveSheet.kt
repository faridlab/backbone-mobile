package id.startapp.presentation.ui.components.navigation

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import id.startapp.presentation.ui.layout.WindowWidthClass
import id.startapp.presentation.ui.layout.currentWindowWidthClass
import id.startapp.presentation.words.LocalWords
import kotlinx.coroutines.launch

/** What an [AdaptiveSheet] becomes on a window wider than compact. */
enum class AdaptiveSheetStyle {
    /** In the middle of the window: a choice to make before going on. */
    Dialog,

    /** Along the end edge at full height: settings of what stays visible beside it, such as filters. */
    Side,
}

internal enum class AdaptiveSheetForm { BottomSheet, Dialog, SideSheet }

internal fun adaptiveSheetForm(width: WindowWidthClass, wideStyle: AdaptiveSheetStyle): AdaptiveSheetForm = when {
    width == WindowWidthClass.Compact -> AdaptiveSheetForm.BottomSheet
    wideStyle == AdaptiveSheetStyle.Side -> AdaptiveSheetForm.SideSheet
    else -> AdaptiveSheetForm.Dialog
}

internal const val SHEET_TAG = "adaptive_sheet"
internal const val SCRIM_TAG = "adaptive_sheet_scrim"

private val DIALOG_MAX_WIDTH = 560.dp
private val SIDE_MAX_WIDTH = 400.dp

/**
 * A layer over the screen with a title, a close button, content that scrolls, and an optional row of
 * actions that stays at the bottom. On a compact window it is a bottom sheet; on a wider one a
 * dialog or a side sheet, as [wideStyle] says.
 *
 * It is open for as long as it is composed. The close button, Back (or Escape), a tap outside and,
 * on a bottom sheet, a swipe down all call [onDismiss], which should stop composing it.
 *
 * The content already scrolls, so it must not hold a lazy list of its own. When the window changes
 * to another form, what [content] only remembers is lost: keep what the person typed outside.
 */
@Composable
fun AdaptiveSheet(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    wideStyle: AdaptiveSheetStyle = AdaptiveSheetStyle.Dialog,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    when (val form = adaptiveSheetForm(currentWindowWidthClass(), wideStyle)) {
        AdaptiveSheetForm.BottomSheet -> {
            val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val scope = rememberCoroutineScope()
            val dismiss by rememberUpdatedState(onDismiss)
            ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
                SheetBody(
                    title = title,
                    onClose = {
                        // Slide away first; the other ways of closing do so by themselves.
                        scope.launch { state.hide() }.invokeOnCompletion { if (!state.isVisible) dismiss() }
                    },
                    modifier = modifier.imePadding(),
                    actions = actions,
                    content = content,
                )
            }
        }
        AdaptiveSheetForm.Dialog, AdaptiveSheetForm.SideSheet ->
            WindowedSheet(title, onDismiss, form == AdaptiveSheetForm.SideSheet, modifier, actions, content)
    }
}

@Composable
private fun WindowedSheet(
    title: String,
    onDismiss: () -> Unit,
    atSide: Boolean,
    modifier: Modifier,
    actions: (@Composable RowScope.() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dismiss by rememberUpdatedState(onDismiss)
    // The dialog takes the whole window so that the sheet can be placed in it, which leaves the tap
    // outside to be noticed here.
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            // Screen readers close with the button, so this has no semantics.
            Box(Modifier.matchParentSize().testTag(SCRIM_TAG).pointerInput(Unit) { detectTapGestures { dismiss() } })
            val placement = if (atSide) {
                Modifier.align(Alignment.CenterEnd).widthIn(max = SIDE_MAX_WIDTH).fillMaxHeight()
            } else {
                Modifier.align(Alignment.Center).safeDrawingPadding().imePadding().padding(24.dp)
                    .widthIn(max = DIALOG_MAX_WIDTH)
            }
            Surface(
                modifier = placement.fillMaxWidth(),
                shape = if (atSide) {
                    MaterialTheme.shapes.extraLarge.copy(topEnd = ZeroCornerSize, bottomEnd = ZeroCornerSize)
                } else {
                    MaterialTheme.shapes.extraLarge
                },
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                SheetBody(
                    title = title,
                    onClose = onDismiss,
                    // A side sheet's surface reaches the window's edges; only what is in it keeps clear.
                    modifier = if (atSide) {
                        modifier.fillMaxHeight().safeDrawingPadding().imePadding().padding(top = 8.dp)
                    } else {
                        modifier.padding(top = 8.dp)
                    },
                    actions = actions,
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun SheetBody(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier,
    actions: (@Composable RowScope.() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().testTag(SHEET_TAG).semantics {
            paneTitle = title
            isTraversalGroup = true
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = LocalWords.current("common.close"))
            }
        }
        // Takes what the title and the actions leave, so the actions never scroll away.
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            content = content,
        )
        if (actions != null) {
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}
