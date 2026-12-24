package id.startapp.presentation.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.screens.home.ScreenOpener
import id.startapp.presentation.screens.main.MainScreen
import id.startapp.presentation.shell.ActionColors
import id.startapp.presentation.shell.AppTab
import id.startapp.presentation.shell.Brand
import id.startapp.presentation.shell.BrandTheme
import id.startapp.presentation.shell.NavigationStyle
import id.startapp.presentation.shell.TabIcons
import id.startapp.presentation.shell.TabMark
import id.startapp.presentation.ui.components.button.PrimaryButton
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private val PRIMARY = Color(0xFF102030)
private val ACTION = Color(0xFFC00000)
private val MARK = Color(0xFFFF00FF)
private val CHOSEN = Color(0xFF00FF00)
private val BORDER = Color(0xFF0000FF)
private const val BUTTON = "button"

/** Nothing at all, and a full square, so that the icon in use shows in the pixels. */
private fun square(filled: Boolean): ImageVector =
    ImageVector.Builder("square", 24.dp, 24.dp, 24f, 24f).apply {
        if (filled) {
            path(fill = androidx.compose.ui.graphics.SolidColor(Color.Black)) {
                moveTo(0f, 0f)
                horizontalLineTo(24f)
                verticalLineTo(24f)
                horizontalLineTo(0f)
                close()
            }
        }
    }.build()

/** What a product's brand changes, as it is drawn. */
@OptIn(ExperimentalTestApi::class)
class BrandStyleTest {

    private val page = ScreenOpener { _, _, _, _, _ ->
        object : ScreenContent {
            @Composable
            override fun Content() = Unit
        }
    }

    private val colors = lightColorScheme(primary = PRIMARY)

    private fun SemanticsNodeInteraction.pixels(): List<Color> {
        val map = captureToImage().toPixelMap()
        return (0 until map.height).flatMap { y -> (0 until map.width).map { x -> map[x, y] } }
    }

    private fun SemanticsNodeInteraction.corner(): Color = captureToImage().toPixelMap()[1, 1]

    private fun SemanticsNodeInteraction.mostCommon(): Color =
        pixels().groupingBy { it }.eachCount().maxBy { it.value }.key

    private fun ComposeUiTest.button(brand: Brand) = setContent {
        BrandTheme(brand, dark = false) {
            PrimaryButton("Go", {}, Modifier.width(200.dp).testTag(BUTTON))
        }
    }

    private fun ComposeUiTest.tabs(brand: Brand, width: Dp = 400.dp) {
        val component = guestShell(listOf(AppTab("saved", "Saved", square(false), page, selectedIcon = square(true))), page)
        setContent {
            BrandTheme(brand, dark = false) { Box(Modifier.size(width, 700.dp)) { MainScreen(component) } }
        }
    }

    private fun ComposeUiTest.tab(label: String) = onNode(hasText(label) and isSelectable())

    @Test
    fun `a main button is primary and a pill unless the brand says otherwise`() = runComposeUiTest {
        button(Brand(lightColors = colors))

        onNodeWithTag(BUTTON).let {
            assertEquals(PRIMARY, it.mostCommon())
            assertNotEquals(PRIMARY, it.corner())
        }
    }

    @Test
    fun `a brand gives main buttons their own colour and shape`() = runComposeUiTest {
        button(Brand(lightColors = colors, lightAction = ActionColors(ACTION, Color.White), buttonShape = RectangleShape))

        onNodeWithTag(BUTTON).let {
            assertEquals(ACTION, it.mostCommon())
            assertEquals(ACTION, it.corner())
        }
    }

    @Test
    fun `the brand's text styles reach the skeleton's buttons`() = runComposeUiTest {
        val large = Typography(labelLarge = TextStyle(fontSize = 30.sp, lineHeight = 40.sp))
        button(Brand(typography = { large }))

        val label = onNodeWithText("Go", useUnmergedTree = true).fetchSemanticsNode()
        // "Go" is under 20dp wide in the default 14sp.
        assertTrue(label.size.width > with(density) { 30.dp.toPx() }, "${label.size}")
    }

    @Test
    fun `a light-only brand stays light when the device is dark`() = runComposeUiTest {
        var background = Color.Unspecified
        setContent {
            BrandTheme(Brand(lightOnly = true, lightColors = colors), dark = true) {
                background = MaterialTheme.colorScheme.background
                Text(if (isSystemInDarkTheme()) "dark device" else "light device")
            }
        }
        waitForIdle()

        assertEquals(colors.background, background)
    }

    @Test
    fun `the default bar draws no line and no border`() = runComposeUiTest {
        tabs(Brand(lightColors = colors))
        tab("Saved").performClick()

        val pixels = tab("Saved").assertIsSelected().pixels()
        assertTrue(listOf(MARK, CHOSEN, BORDER).none { it in pixels })
    }

    @Test
    fun `a styled bar marks the selected tab and still announces it`() = styled(width = 400.dp)

    @Test
    fun `a styled rail does the same and shows its header`() = styled(width = 700.dp)

    private fun styled(width: Dp) = runComposeUiTest {
        val style = NavigationStyle(
            mark = TabMark.Line,
            markColor = MARK,
            selectedColor = CHOSEN,
            borderColor = BORDER,
            railHeader = { Text("Logo") },
        )
        tabs(Brand(navigation = { style }, homeIcon = TabIcons(Icons.Default.Home)), width)

        tab("Saved").assertIsNotSelected().let { assertTrue(MARK !in it.pixels()) }
        tab("Saved").performClick()
        waitForIdle()

        val pixels = tab("Saved").assertIsSelected().pixels()
        assertTrue(MARK in pixels, "no line")
        // The filled square is the selected icon; its area is far more than a label's strokes.
        assertTrue(pixels.count { it == CHOSEN } > pixels.size / 40, "no selected icon")
        tab("Home").assertIsNotSelected()
        if (width > 600.dp) {
            onNodeWithText("Logo").assertIsDisplayed()
        } else {
            onNodeWithText("Logo").assertDoesNotExist()
        }
    }
}
