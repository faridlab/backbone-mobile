package id.startapp.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.screens.home.ScreenOpener
import id.startapp.presentation.screens.main.MainScreen
import id.startapp.presentation.shell.AppTab
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class TabLabelTest {

    private val page = ScreenOpener { _, _, _, _, _ ->
        object : ScreenContent {
            @Composable
            override fun Content() = Unit
        }
    }

    @Test
    fun `tab labels keep one line at the largest text size`() = runComposeUiTest {
        val long = "Everything saved for later"
        val main = guestShell(listOf(AppTab("saved", long, Icons.Default.Home, page)), page)

        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 3f)) {
                // A phone's width.
                Box(Modifier.size(360.dp, 700.dp)) { MainScreen(main) }
            }
        }

        val results = mutableListOf<TextLayoutResult>()
        onNodeWithText(long, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        assertEquals(1, results.single().lineCount)
    }
}
