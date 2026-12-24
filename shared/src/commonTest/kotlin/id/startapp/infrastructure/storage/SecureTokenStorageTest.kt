package id.startapp.infrastructure.storage

import id.startapp.domain.auth.entity.AuthToken
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SecureTokenStorageTest {

    private val secureStorage = InMemorySecureStorage()
    private val storage = SecureTokenStorage(secureStorage)

    @Test
    fun `reads back the time the token was issued and its lifetime`() = runTest {
        val token = AuthToken("access", "refresh", expiresIn = 900, issuedAt = 1_700_000_000_000)

        storage.storeToken(token)

        assertEquals(token, storage.getToken())
    }

    @Test
    fun `reports a token stored long ago as expired`() = runTest {
        storage.storeToken(AuthToken("access", "refresh", expiresIn = 900, issuedAt = 1_700_000_000_000))

        assertTrue(storage.isTokenExpired())
    }

    @Test
    fun `reports a token with an unreadable lifetime as expired`() = runTest {
        secureStorage.storeAccessToken("access", lifetime = "")
        secureStorage.storeRefreshToken("refresh")

        assertTrue(storage.isTokenExpired())
    }

    @Test
    fun `clears the lifetime together with the tokens`() = runTest {
        storage.storeToken(AuthToken("access", "refresh", expiresIn = 900))

        storage.clearToken()

        assertNull(storage.getToken())
        assertNull(secureStorage.getAccessTokenLifetime())
    }
}

private class InMemorySecureStorage : SecureStorage {
    private val values = mutableMapOf<String, String>()

    override suspend fun storeAccessToken(token: String, lifetime: String) {
        values[SecureStorage.KEY_ACCESS_TOKEN] = token
        values[SecureStorage.KEY_ACCESS_TOKEN_LIFETIME] = lifetime
    }
    override suspend fun getAccessToken(): String? = values[SecureStorage.KEY_ACCESS_TOKEN]
    override suspend fun getAccessTokenLifetime(): String? = values[SecureStorage.KEY_ACCESS_TOKEN_LIFETIME]
    override suspend fun clearAccessToken() {
        values.remove(SecureStorage.KEY_ACCESS_TOKEN)
        values.remove(SecureStorage.KEY_ACCESS_TOKEN_LIFETIME)
    }
    override suspend fun storeRefreshToken(token: String) = values.set(SecureStorage.KEY_REFRESH_TOKEN, token)
    override suspend fun getRefreshToken(): String? = values[SecureStorage.KEY_REFRESH_TOKEN]
    override suspend fun clearRefreshToken() { values.remove(SecureStorage.KEY_REFRESH_TOKEN) }
    override suspend fun storeOAuthToken(provider: String, token: String) = values.set(provider, token)
    override suspend fun getOAuthToken(provider: String): String? = values[provider]
    override suspend fun clearOAuthTokens() = Unit
    override suspend fun clearAll() = values.clear()
}
