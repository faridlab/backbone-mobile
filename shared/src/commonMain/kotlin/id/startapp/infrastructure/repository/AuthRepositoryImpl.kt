package id.startapp.infrastructure.repository

import id.startapp.domain.auth.entity.AuthToken
import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.auth.entity.RegisterResult
import id.startapp.domain.auth.entity.User
import id.startapp.domain.auth.entity.VerifyEmailResult
import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.domain.types.Result
import id.startapp.domain.types.NetworkError
import id.startapp.infrastructure.network.TokenRefreshProvider
import id.startapp.infrastructure.network.api.AuthApi
import id.startapp.infrastructure.storage.TokenStorage

/**
 * Implementation of AuthRepository.
 *
 * Handles authentication operations by combining API calls with local token storage.
 */
class AuthRepositoryImpl(
    private val authApiClient: AuthApi,
    private val tokenStorage: TokenStorage,
    private val tokenRefreshProvider: TokenRefreshProvider,
    private val profileCache: UserProfileCache? = null,
    private val clearLocalUserData: suspend () -> Result<Unit> = { Result.Success(Unit) },
) : AuthRepository {

    override suspend fun login(email: String, password: String): Result<LoginResult> {
        return when (val result = authApiClient.login(email, password)) {
            is Result.Success -> {
                when (val login = result.data) {
                    is LoginResult.SignedIn -> tokenStorage.storeToken(login.token)
                    is LoginResult.TwoFactorRequired -> Unit // no session yet, so nothing to store
                }
                result
            }
            is Result.Error -> result
        }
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
            tokenStorage.getRefreshToken()?.let { authApiClient.logout(it) }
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
}
