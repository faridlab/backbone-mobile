package id.startapp.presentation.ui

import androidx.compose.ui.unit.dp
import id.startapp.presentation.ui.components.navigation.AdaptiveSheetForm
import id.startapp.presentation.ui.components.navigation.AdaptiveSheetStyle
import id.startapp.presentation.ui.components.navigation.adaptiveSheetForm
import id.startapp.presentation.ui.layout.WindowWidthClass
import kotlin.test.Test
import kotlin.test.assertEquals

class AdaptiveLayoutTest {

    @Test
    fun `the width classes change at 600 and 840 dp`() {
        assertEquals(WindowWidthClass.Compact, WindowWidthClass.of(0.dp))
        assertEquals(WindowWidthClass.Compact, WindowWidthClass.of(599.9.dp))
        assertEquals(WindowWidthClass.Medium, WindowWidthClass.of(600.dp))
        assertEquals(WindowWidthClass.Medium, WindowWidthClass.of(839.9.dp))
        assertEquals(WindowWidthClass.Expanded, WindowWidthClass.of(840.dp))
    }

    @Test
    fun `a compact window gets a bottom sheet whatever the wide style`() {
        AdaptiveSheetStyle.entries.forEach {
            assertEquals(AdaptiveSheetForm.BottomSheet, adaptiveSheetForm(WindowWidthClass.Compact, it))
        }
    }

    @Test
    fun `a wider window gets the form its style names`() {
        listOf(WindowWidthClass.Medium, WindowWidthClass.Expanded).forEach {
            assertEquals(AdaptiveSheetForm.Dialog, adaptiveSheetForm(it, AdaptiveSheetStyle.Dialog))
            assertEquals(AdaptiveSheetForm.SideSheet, adaptiveSheetForm(it, AdaptiveSheetStyle.Side))
        }
    }
}
