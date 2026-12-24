package id.startapp.infrastructure.repository

import id.startapp.domain.auth.entity.AuthToken
import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.auth.entity.RegisterResult
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.auth.entity.User
import id.startapp.domain.auth.entity.VerifyEmailResult
import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.domain.types.Result
import id.startapp.domain.types.NetworkError
import id.startapp.infrastructure.network.TokenRefreshProvider
import id.startapp.infrastructure.network.api.AuthApi
import id.startapp.infrastructure.storage.KeyValueStorage
import id.startapp.infrastructure.storage.TokenStorage
import kotlinx.coroutines.CancellationException

/**
 * Implementation of AuthRepository.
 *
 * Handles authentication operations by combining API calls with local token storage.
 *
 * @param ownerStorage Remembers whose data is on the device. Without it no sign-in can be matched
 * to that data, so every sign-in clears it.
 */
class AuthRepositoryImpl(
    private val authApiClient: AuthApi,
    private val tokenStorage: TokenStorage,
    private val tokenRefreshProvider: TokenRefreshProvider,
    private val profileCache: UserProfileCache? = null,
    private val clearLocalUserData: suspend () -> Result<Unit> = { Result.Success(Unit) },
    private val ownerStorage: KeyValueStorage? = null,
) : AuthRepository {

    override suspend fun login(email: String, password: String): Result<LoginResult> {
        val result = authApiClient.login(email, password)
        // A second step still to come means no session yet, so there is nothing to store
        val token = ((result as? Result.Success)?.data as? LoginResult.SignedIn)?.token
            ?: return result
        return when (val started = startSession(token)) {
            is Result.Success -> result
            is Result.Error -> started
        }
    }

    override suspend fun completeMfaLogin(mfaToken: String, factor: SecondFactor): Result<AuthToken> {
        return when (val result = authApiClient.completeMfaLogin(mfaToken, factor)) {
            is Result.Success -> startSession(result.data).map { result.data }
            is Result.Error -> result
        }
    }

    override suspend fun startTwoFactorEnrolment(mfaToken: String): Result<TwoFactorSetup> =
        authApiClient.startTwoFactorEnrolment(mfaToken)

    override suspend fun confirmTwoFactorEnrolment(mfaToken: String, code: String): Result<List<String>> {
        return when (val result = authApiClient.confirmTwoFactorEnrolment(mfaToken, code)) {
            is Result.Success -> startSession(result.data.token).map { result.data.backupCodes }
            is Result.Error -> result
        }
    }

    /**
     * Store the token of a fresh sign-in. Unless the token names the same user the data on this
     * device belongs to, that data is deleted first; if it cannot be, nobody is signed in.
     */
    private suspend fun startSession(token: AuthToken): Result<Unit> {
        val userId = accessTokenSubject(token.accessToken)
        if (userId == null || userId != ownerStorage?.getString(KEY_DATA_OWNER)) {
            val cleared = try {
                profileCache?.clear()
                clearLocalUserData()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.Error(NetworkError.DatabaseError(e.message))
            }
            if (cleared is Result.Error) return cleared
        }
        ownerStorage?.putString(KEY_DATA_OWNER, userId)
        tokenStorage.storeToken(token)
        return Result.Success(Unit)
    }

    override suspend fun loginWithOAuth(provider: String, token: String): Result<AuthToken> {
        // OAuth is a planned feature for future implementation.
        // This would integrate with providers like Google, Apple, Facebook.
        return Result.Error(NetworkError.UnknownError(
            Exception("OAuth login is not yet implemented. Planned for future release.")
        ))
    }

    override suspend fun logout(): Result<Unit> {
        try {
            // The server can only revoke the session it is told about
            tokenStorage.getRefreshToken()?.let { authApiClient.logout(it, everywhere = false) }
            // Clear local tokens, cached profile
            tokenStorage.clearToken()
            profileCache?.clear()
        } catch (e: Exception) {
            // Even if API call fails, clear all local state
            tokenStorage.clearToken()
            profileCache?.clear()
        }
        return clearLocalUserData()
    }

    override suspend fun endAllSessions(): Result<Unit> {
        // The server answers success to a token it no longer knows, and ends nothing then. A token it
        // has just issued is one it knows.
        val token = when (val refreshed = refreshToken()) {
            is Result.Success -> refreshed.data
            is Result.Error -> return refreshed
        }
        val ended = authApiClient.logout(token.refreshToken, everywhere = true)
        if (ended is Result.Success) tokenStorage.clearToken()
        return ended
    }

    override suspend fun refreshToken(): Result<AuthToken> {
        // The backend revokes the whole session when a refresh token is used twice, so every refresh
        // goes through the one provider that keeps them in line.
        return tokenRefreshProvider.refreshToken(failedAccessToken = tokenStorage.getAccessToken())
    }

    override suspend fun getCurrentUser(): Result<User> {
        // Try cache first for instant display
        val cached = profileCache?.get()
        if (cached != null) return Result.Success(cached)

        return when (val result = authApiClient.getCurrentUser()) {
            is Result.Success -> {
                profileCache?.put(result.data)
                result
            }
            is Result.Error -> {
                // Fall back to stale cache when offline
                val stale = profileCache?.getStale()
                if (stale != null) Result.Success(stale) else result
            }
        }
    }

    override suspend fun isAuthenticated(): Boolean {
        // An expired access token is renewed by the next request, so the refresh token decides
        return tokenStorage.getRefreshToken() != null
    }

    override suspend fun getStoredToken(): AuthToken? {
        return if (isAuthenticated()) tokenStorage.getToken() else null
    }

    override suspend fun register(
        email: String,
        password: String,
        confirmPassword: String
    ): Result<RegisterResult> {
        return authApiClient.register(email, password, confirmPassword)
    }

    override suspend fun verifyEmail(
        email: String,
        verificationToken: String
    ): Result<VerifyEmailResult> {
        return authApiClient.verifyEmail(email, verificationToken)
    }

    override suspend fun resendVerification(email: String): Result<Unit> {
        return authApiClient.resendVerification(email)
    }

    override suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit> {
        val refreshToken = tokenStorage.getRefreshToken()
            ?: return Result.Error(NetworkError.Unauthorized())
        return authApiClient.changePassword(refreshToken, currentPassword, newPassword, confirmPassword)
    }

    override suspend fun requestPasswordReset(email: String): Result<Unit> {
        return authApiClient.requestPasswordReset(email)
    }

    override suspend fun resetPassword(
        email: String,
        token: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit> {
        return authApiClient.resetPassword(
            email = email,
            token = token,
            newPassword = newPassword,
            confirmPassword = confirmPassword
        )
    }

    private companion object {
        const val KEY_DATA_OWNER = "local_data_owner"
    }
}
