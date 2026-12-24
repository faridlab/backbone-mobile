package id.startapp.application.usecases.auth

import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.auth.entity.AuthToken
import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.auth.entity.RegisterResult
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.User
import id.startapp.domain.auth.entity.VerifyEmailResult
import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.screens.auth.AuthFormUseCases
import kotlinx.coroutines.CompletableDeferred

/**
 * Fake AuthRepository for unit testing use cases.
 *
 * Configurable via lambda properties to control success/failure behavior.
 */
class FakeAuthRepository : AuthRepository {

    var loginResult: Result<LoginResult> = Result.Success(
        LoginResult.SignedIn(
            AuthToken(
                accessToken = "test-access-token",
                refreshToken = "test-refresh-token",
                expiresIn = 3600
            )
        )
    )

    var registerResult: Result<RegisterResult> = Result.Success(
        RegisterResult(
            email = "test@example.com",
            message = "Check your inbox"
        )
    )

    var verifyEmailResult: Result<VerifyEmailResult> = Result.Success(
        VerifyEmailResult(emailVerified = true)
    )

    var logoutResult: Result<Unit> = Result.Success(Unit)
    var refreshTokenResult: Result<AuthToken> = Result.Success(
        AuthToken(accessToken = "new-token", refreshToken = "new-refresh", expiresIn = 3600)
    )
    var getCurrentUserResult: Result<User> = Result.Error(NetworkError.Unauthorized())
    var resendVerificationResult: Result<Unit> = Result.Success(Unit)
    var requestPasswordResetResult: Result<Unit> = Result.Success(Unit)
    var resetPasswordResult: Result<Unit> = Result.Success(Unit)

    var loginCallCount = 0
    var registerCallCount = 0
    var verifyEmailCallCount = 0
    var lastLoginEmail: String? = null
    var lastRegisterEmail: String? = null

    /** The sign-up, verification and recovery requests, in order. */
    val formCalls = mutableListOf<String>()

    /** While set, those requests wait for it, so a test can act while one is in flight. */
    var gate: CompletableDeferred<Unit>? = null

    private suspend fun formCall(call: String) {
        formCalls += call
        gate?.await()
    }

    var mfaResult: Result<AuthToken> = Result.Success(
        AuthToken(accessToken = "mfa-access", refreshToken = "mfa-refresh", expiresIn = 3600)
    )
    val mfaAttempts = mutableListOf<Pair<String, SecondFactor>>()

    override suspend fun completeMfaLogin(mfaToken: String, factor: SecondFactor): Result<AuthToken> {
        mfaAttempts += mfaToken to factor
        return mfaResult
    }

    override suspend fun login(email: String, password: String): Result<LoginResult> {
        loginCallCount++
        lastLoginEmail = email
        return loginResult
    }

    override suspend fun loginWithOAuth(provider: String, token: String): Result<AuthToken> {
        return refreshTokenResult
    }

    var startEnrolmentResult: Result<TwoFactorSetup> =
        Result.Success(TwoFactorSetup("SECRETKEY", "otpauth://totp/x"))
    var confirmEnrolmentResult: Result<List<String>> = Result.Success(listOf("backup-1", "backup-2"))

    override suspend fun startTwoFactorEnrolment(mfaToken: String): Result<TwoFactorSetup> {
        formCall("enrol $mfaToken")
        return startEnrolmentResult
    }

    override suspend fun confirmTwoFactorEnrolment(mfaToken: String, code: String): Result<List<String>> {
        formCall("enrol-confirm $mfaToken $code")
        return confirmEnrolmentResult
    }

    var changePasswordResult: Result<Unit> = Result.Success(Unit)

    override suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
    ): Result<Unit> {
        formCall("change $currentPassword $newPassword")
        return changePasswordResult
    }

    var logoutCallCount = 0
    var endAllSessionsResult: Result<Unit> = Result.Success(Unit)
    var endAllSessionsCallCount = 0

    override suspend fun logout(): Result<Unit> {
        logoutCallCount++
        return logoutResult
    }

    override suspend fun endAllSessions(): Result<Unit> {
        endAllSessionsCallCount++
        return endAllSessionsResult
    }

    override suspend fun refreshToken(): Result<AuthToken> = refreshTokenResult

    override suspend fun getCurrentUser(): Result<User> = getCurrentUserResult

    override suspend fun isAuthenticated(): Boolean = true

    override suspend fun getStoredToken(): AuthToken? = null

    override suspend fun register(
        email: String,
        password: String,
        confirmPassword: String
    ): Result<RegisterResult> {
        registerCallCount++
        lastRegisterEmail = email
        formCall("register $email")
        return registerResult
    }

    override suspend fun verifyEmail(
        email: String,
        verificationToken: String
    ): Result<VerifyEmailResult> {
        verifyEmailCallCount++
        formCall("verify $email $verificationToken")
        return verifyEmailResult
    }

    override suspend fun resendVerification(email: String): Result<Unit> {
        formCall("resend $email")
        return resendVerificationResult
    }

    override suspend fun requestPasswordReset(email: String): Result<Unit> {
        formCall("forgot $email")
        return requestPasswordResetResult
    }

    override suspend fun resetPassword(
        email: String,
        token: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit> {
        formCall("reset $email $token")
        return resetPasswordResult
    }
}

/** The use cases of the sign-up and recovery forms, over this repository. */
fun FakeAuthRepository.useCases() = AuthFormUseCases(
    register = RegisterUseCase(this),
    verifyEmail = VerifyEmailUseCase(this),
    resendVerification = ResendVerificationUseCase(this),
    requestPasswordReset = RequestPasswordResetUseCase(this),
    resetPassword = ResetPasswordUseCase(this),
)
