package id.startapp.presentation.util

import kotlin.test.Test
import kotlin.test.assertEquals

class ShareHelperTest {

    @Test
    fun whatsAppUrlEscapesCharactersThatWouldCutTheMessage() {
        val url = ShareHelper.whatsAppUrl("6281234567890", "Tea & milk #2 1+1")

        assertEquals("https://wa.me/6281234567890?text=Tea%20%26%20milk%20%232%201%2B1", url?.absoluteString)
    }
}
