package id.startapp.infrastructure.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ApiBaseUrlTest {

    @Test
    fun aConfiguredAddressIsUsedInBothKindsOfBuild() {
        assertEquals("https://api.test", resolveApiBaseUrl("https://api.test", isDebug = true))
        assertEquals("https://api.test", resolveApiBaseUrl("https://api.test", isDebug = false))
    }

    @Test
    fun aDebugBuildWithoutAnAddressUsesTheLocalBackend() {
        assertEquals("http://localhost:3000", resolveApiBaseUrl(null, isDebug = true))
        assertEquals("http://localhost:3000", resolveApiBaseUrl("", isDebug = true))
    }

    @Test
    fun aReleaseBuildWithoutAnAddressFails() {
        assertFailsWith<IllegalStateException> { resolveApiBaseUrl(null, isDebug = false) }
        assertFailsWith<IllegalStateException> { resolveApiBaseUrl("", isDebug = false) }
    }
}
