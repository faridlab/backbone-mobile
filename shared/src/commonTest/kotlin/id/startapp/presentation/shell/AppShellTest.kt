package id.startapp.presentation.shell

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import id.startapp.presentation.screens.home.ScreenOpener
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private fun tab(id: String) = AppTab(id, id, Icons.Default.Home, ScreenOpener { _, _, _, _, _ -> error("not opened") })

class AppShellTest {

    @Test
    fun `two tabs fit beside Home and Account`() {
        assertEquals(2, AppShell(tabs = listOf(tab("a"), tab("b"))).tabs.size)
    }

    @Test
    fun `a third tab is refused with a message that says why`() {
        val refusal = assertFailsWith<IllegalArgumentException> {
            AppShell(tabs = listOf(tab("a"), tab("b"), tab("c")))
        }

        assertTrue("only 2 fit" in refusal.message.orEmpty())
    }

    @Test
    fun `the inbox is off unless the product switches it on`() {
        assertFalse(AppShell().inbox)
    }

    @Test
    fun `with the inbox on the product still has two tabs and no more`() {
        assertEquals(2, AppShell(tabs = listOf(tab("a"), tab("b")), inbox = true).tabs.size)

        val refusal = assertFailsWith<IllegalArgumentException> {
            AppShell(tabs = listOf(tab("a"), tab("b"), tab("c")), inbox = true)
        }
        assertTrue("only 2 fit beside Home, the inbox and Account" in refusal.message.orEmpty())
    }

    @Test
    fun `two tabs with one id are refused`() {
        assertFailsWith<IllegalArgumentException> { AppShell(tabs = listOf(tab("a"), tab("a"))) }
    }

    @Test
    fun `two settings items with one id are refused`() {
        val item = SettingsItem("a", "A", ScreenOpener { _, _, _, _, _ -> error("not opened") })

        assertFailsWith<IllegalArgumentException> {
            AccountContent(settings = listOf(SettingsSection("One", listOf(item)), SettingsSection("Two", listOf(item))))
        }
    }
}
