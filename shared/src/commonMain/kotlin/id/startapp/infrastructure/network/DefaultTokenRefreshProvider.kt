package id.startapp.infrastructure.network

import id.startapp.domain.auth.entity.AuthToken
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.api.AuthApi
import id.startapp.infrastructure.storage.TokenStorage
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Default token refresh implementation (Phase 9D — token rotation dedup).
 *
 * Uses a dedicated unauthenticated [AuthApi] client to avoid recursion
 * (the authenticated client calls this provider on 401, so the refresh
 * call must NOT go through the authenticated client).
 *
 * ## Concurrency model
 *
 * A [Mutex] serialises all concurrent refresh attempts so that N simultaneous
 * 401 responses trigger exactly ONE network call to the refresh endpoint:
 *
 * 1. Coroutine A acquires the mutex — its token is still the stored one — calls the refresh API.
 * 2. Coroutines B, C, … block on `withLock`.
 * 3. A stores the new token and releases the mutex.
 * 4. B acquires the mutex — double-check: the stored token is no longer the one that failed — returns it.
 * 5. C acquires the mutex — same — returns the already-refreshed token.
 *
 * The double-check on entry is the critical dedup step. It compares tokens instead of asking whether
 * the stored one has expired, because the server can refuse a token that still looks valid here
 * (revoked, or a device clock that runs behind).
 */
class DefaultTokenRefreshProvider(
    private val refreshApiClient: AuthApi,
    private val tokenStorage: TokenStorage,
) : TokenRefreshProvider {

    private val refreshMutex = Mutex()

    override suspend fun refreshToken(failedAccessToken: String?): Result<AuthToken> = refreshMutex.withLock {
        val current = tokenStorage.getToken()
        if (current != null && current.accessToken != failedAccessToken) {
            return@withLock Result.Success(current)
        }

        val refreshToken = tokenStorage.getRefreshToken()
            ?: return@withLock Result.Error(NetworkError.Unauthorized())

        val result = refreshApiClient.refreshToken(refreshToken)
        when {
            result is Result.Success -> tokenStorage.storeToken(result.data)
            // Offline, a timeout or a server fault says nothing about the session, so it is kept.
            result is Result.Error && result.error is NetworkError.Unauthorized -> tokenStorage.clearToken()
        }
        result
    }
}
