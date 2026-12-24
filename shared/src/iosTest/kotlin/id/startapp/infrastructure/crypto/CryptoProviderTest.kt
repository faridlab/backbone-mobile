package id.startapp.infrastructure.crypto

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class CryptoProviderTest {

    /** Keeps keys in memory: the Keychain is not available to a test binary that is not an app. */
    private class Install {
        private val keys = mutableMapOf<String, String>()
        fun openApp() = CryptoProvider(loadKey = keys::get, saveKey = { name, key -> keys[name] = key })
    }

    @Test
    fun decryptsAfterTheAppRestarts() {
        val install = Install()
        val encrypted = install.openApp().encrypt("private text ✓")

        assertNotEquals("private text ✓", encrypted)
        assertEquals("private text ✓", install.openApp().decrypt(encrypted))
    }

    @Test
    fun handlesEmptyText() {
        val crypto = Install().openApp()

        assertEquals("", crypto.decrypt(crypto.encrypt("")))
    }

    @Test
    fun anotherInstallCannotDecrypt() {
        val encrypted = Install().openApp().encrypt("private text")

        assertFailsWith<IllegalStateException> { Install().openApp().decrypt(encrypted) }
    }
}
