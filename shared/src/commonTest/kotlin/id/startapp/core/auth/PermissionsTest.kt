package id.startapp.core.auth

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The grant shapes the backend issues, the same cases the web app holds its check to. */
class PermissionsTest {

    @Test
    fun `an exact grant matches`() {
        assertTrue(hasPermission(listOf("user:write"), "user:write"))
        assertFalse(hasPermission(listOf("user:write"), "user:read"))
    }

    @Test
    fun `the superuser grant covers everything`() {
        for (root in listOf(listOf("*:*"), listOf("*"))) {
            assertTrue(hasPermission(root, "invoice:read"))
            assertTrue(hasPermission(root, "order:write"))
        }
    }

    @Test
    fun `a resource wildcard covers one resource`() {
        assertTrue(hasPermission(listOf("invoice:*"), "invoice:read"))
        assertFalse(hasPermission(listOf("invoice:*"), "order:read"))
    }

    @Test
    fun `an action wildcard covers one action`() {
        assertTrue(hasPermission(listOf("*:read"), "invoice:read"))
        assertFalse(hasPermission(listOf("*:read"), "invoice:write"))
    }

    @Test
    fun `an empty list allows nothing`() {
        assertFalse(hasPermission(emptyList(), "product:read"))
        assertFalse(hasPermission(listOf("other:thing"), "invoice:read"))
    }

    @Test
    fun `an absent list hides nothing`() {
        assertTrue(hasPermission(null, "product:read"))
        assertTrue(hasPermission(null, "product:purge"))
    }

    @Test
    fun `a grant without an action covers only itself`() {
        assertFalse(hasPermission(listOf("order"), "order:read"))
        assertTrue(hasPermission(listOf("commerce.orders.ship"), "commerce.orders.ship"))
    }
}
