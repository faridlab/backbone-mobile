package id.startapp.presentation.ui

import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import id.startapp.presentation.ui.components.navigation.AdaptiveSheet
import id.startapp.presentation.ui.components.navigation.AdaptiveSheetStyle
import id.startapp.presentation.ui.components.navigation.SCRIM_TAG
import id.startapp.presentation.ui.components.navigation.SHEET_TAG
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AdaptiveSheetTest {

    private var dismissed = 0

    /** Shows the sheet as in a window [widthPx] wide, until it asks to be dismissed. */
    private fun ComposeUiTest.show(widthPx: Int, style: AdaptiveSheetStyle = AdaptiveSheetStyle.Dialog) {
        setContent {
            WindowOfWidth(widthPx) {
                var open by remember { mutableStateOf(true) }
                if (open) {
                    AdaptiveSheet(
                        title = "Choose",
                        onDismiss = {
                            dismissed++
                            open = false
                        },
                        wideStyle = style,
                        actions = { TextButton(onClick = {}) { Text("Apply") } },
                    ) {
                        repeat(60) { Text("Row $it", Modifier.height(48.dp)) }
                    }
                }
            }
        }
    }

    @Composable
    private fun WindowOfWidth(widthPx: Int, content: @Composable () -> Unit) {
        val window = object : WindowInfo {
            override val isWindowFocused = true
            override val containerSize = IntSize(widthPx, widthPx)
        }
        CompositionLocalProvider(LocalWindowInfo provides window, content = content)
    }

    private fun ComposeUiTest.closeButtonCloses() {
        onNodeWithContentDescription("Close").performClick()
        waitForIdle()

        assertEquals(1, dismissed)
        onNodeWithText("Choose").assertDoesNotExist()
    }

    private fun ComposeUiTest.sheetBounds() = onNodeWithTag(SHEET_TAG).fetchSemanticsNode().boundsInRoot

    // A test window is 1 pixel to 1 dp, so these widths are the classes' widths.
    private val compact = 400
    private val wide = 900

    @Test
    fun `the title and pane are announced and only the content scrolls`() = runComposeUiTest {
        show(wide)

        onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Choose")).assertIsDisplayed()
        onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertIsDisplayed()
        onNodeWithText("Apply").assertIsDisplayed()

        onNodeWithText("Row 59").performScrollTo().assertIsDisplayed()

        onNodeWithText("Apply").assertIsDisplayed()
        onNodeWithText("Choose").assertIsDisplayed()
    }

    @Test
    fun `the close button closes a bottom sheet`() = runComposeUiTest {
        show(compact)
        closeButtonCloses()
    }

    @Test
    fun `the close button closes a dialog`() = runComposeUiTest {
        show(wide)
        closeButtonCloses()
    }

    @Test
    fun `a tap outside closes a dialog and a tap inside does not`() = runComposeUiTest {
        show(wide)

        onNodeWithTag(SHEET_TAG).performTouchInput { click(Offset(1f, height / 2f)) }
        waitForIdle()
        assertEquals(0, dismissed)

        onNodeWithTag(SCRIM_TAG).performTouchInput { click(Offset(1f, 1f)) }
        waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun `a side sheet lies along the end edge and a tap outside closes it`() = runComposeUiTest {
        show(wide, AdaptiveSheetStyle.Side)

        val window = onNodeWithTag(SCRIM_TAG).fetchSemanticsNode().boundsInRoot
        val sheet = sheetBounds()
        assertEquals(window.right, sheet.right)
        assertTrue(sheet.left > window.left, "sheet $sheet in $window")

        onNodeWithTag(SCRIM_TAG).performTouchInput { click(Offset(1f, 1f)) }
        waitForIdle()
        assertEquals(1, dismissed)
    }
}
