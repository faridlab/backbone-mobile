package id.startapp.presentation.util

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InAppBrowserTest {

    @Test
    fun `only web addresses open in the browser tab`() {
        assertTrue(isWebAddress("https://pay.test/1"))
        assertTrue(isWebAddress("HTTP://localhost:3000"))
        listOf("", "pay.test/1", "mobileapp://return", "javascript:alert(1)", "file:///etc/hosts").forEach {
            assertFalse(isWebAddress(it), it)
        }
    }
}
