package id.startapp.presentation.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.startapp.presentation.shell.ActionColors
import id.startapp.presentation.shell.Brand
import id.startapp.presentation.shell.BrandTheme
import id.startapp.presentation.ui.components.button.PrimaryButton
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private val PRIMARY = Color(0xFF102030)
private val ACTION = Color(0xFFC00000)
private const val BUTTON = "button"

/** What a product's brand changes, as it is drawn. */
@OptIn(ExperimentalTestApi::class)
class BrandStyleTest {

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
}
