package id.startapp.infrastructure.network

import id.startapp.domain.auth.entity.AuthToken
import id.startapp.domain.types.Result

/**
 * Abstraction for token refresh to break circular dependency:
 * HttpClient → AuthRepository → AuthApiClient → HttpClient.
 *
 * The authenticated HttpClient can use this to transparently refresh
 * tokens on 401 responses without knowing about AuthRepository.
 */
interface TokenRefreshProvider {
    /**
     * Get a token to use instead of [failedAccessToken], which the server refused.
     *
     * An error leaves the stored session as it was, unless the refresh endpoint itself refused the
     * refresh token: only then is the session over and the stored token gone.
     */
    suspend fun refreshToken(failedAccessToken: String?): Result<AuthToken>
}
