package id.startapp.infrastructure.storage

import id.startapp.domain.auth.entity.AuthToken

/**
 * [TokenStorage] on top of the platform's [SecureStorage].
 *
 * Shared by every platform so that the token's lifetime is kept the same way everywhere.
 */
class SecureTokenStorage(
    private val secureStorage: SecureStorage
) : TokenStorage {

    override suspend fun storeToken(token: AuthToken) {
        secureStorage.storeAccessToken(
            token = token.accessToken,
            lifetime = "${token.issuedAt}$LIFETIME_SEPARATOR${token.expiresIn}"
        )
        secureStorage.storeRefreshToken(token.refreshToken)
    }

    override suspend fun getToken(): AuthToken? {
        val accessToken = secureStorage.getAccessToken() ?: return null
        val refreshToken = secureStorage.getRefreshToken() ?: return null
        val lifetime = secureStorage.getAccessTokenLifetime()?.split(LIFETIME_SEPARATOR).orEmpty()
        // A token stored without a lifetime has an unknown age, so it reads as already expired:
        // calling it fresh would hide that it must be refreshed.
        return AuthToken(
            accessToken = accessToken,
            refreshToken = refreshToken,
            issuedAt = lifetime.getOrNull(0)?.toLongOrNull() ?: 0L,
            expiresIn = lifetime.getOrNull(1)?.toLongOrNull() ?: 0L
        )
    }

    override suspend fun getAccessToken(): String? = secureStorage.getAccessToken()

    override suspend fun getRefreshToken(): String? = secureStorage.getRefreshToken()

    override suspend fun hasToken(): Boolean = getAccessToken() != null

    override suspend fun isTokenExpired(): Boolean = getToken()?.isExpired() ?: true

    override suspend fun isTokenExpiringSoon(withinSeconds: Long): Boolean =
        getToken()?.isExpiringSoon(withinSeconds) ?: true

    override suspend fun clearToken() {
        secureStorage.clearAccessToken()
        secureStorage.clearRefreshToken()
    }

    override suspend fun getTokenIssuedAt(): Long? = getToken()?.issuedAt

    override suspend fun getTokenExpiresAt(): Long? = getToken()?.expiresAt?.epochSeconds

    private companion object {
        const val LIFETIME_SEPARATOR = ":"
    }
}
