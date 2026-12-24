package id.startapp.infrastructure.network.api

import id.startapp.domain.auth.entity.AuthToken
import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.auth.entity.RegisterResult
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.auth.entity.User
import id.startapp.domain.auth.entity.VerifyEmailResult
import id.startapp.domain.types.Result

/** The second step of a two-factor sign-in. */
interface SecondFactorApi {

    suspend fun completeMfaLogin(mfaToken: String, factor: SecondFactor): Result<AuthToken>

    /** Starts the enrolment a sign-in is held for. */
    suspend fun startTwoFactorEnrolment(mfaToken: String): Result<TwoFactorSetup>

    /** Confirms that enrolment with the first code, which also completes the sign-in. */
    suspend fun confirmTwoFactorEnrolment(mfaToken: String, code: String): Result<EnrolledSignIn>
}

/** @property backupCodes answered this once */
class EnrolledSignIn(val token: AuthToken, val backupCodes: List<String>)

/** Changing and recovering a password. */
interface PasswordApi {

    /**
     * @param refreshToken Says who asks. That session stays; the account's others end
     */
    suspend fun changePassword(
        refreshToken: String,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit>

    suspend fun requestPasswordReset(email: String): Result<Unit>

    suspend fun resetPassword(
        email: String,
        token: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit>
}

/**
 * Contract for authentication API operations.
 *
 * Extracted as an interface to follow Dependency Inversion Principle,
 * allowing [AuthRepositoryImpl][id.startapp.infrastructure.repository.AuthRepositoryImpl]
 * to be tested with fakes in commonTest (no Ktor dependency needed).
 *
 * @see AuthApiClient for the Ktor-based production implementation
 */
interface AuthApi : SecondFactorApi, PasswordApi {

    suspend fun login(email: String, password: String): Result<LoginResult>

    suspend fun register(
        email: String,
        password: String,
        confirmPassword: String
    ): Result<RegisterResult>

    suspend fun verifyEmail(
        email: String,
        verificationToken: String
    ): Result<VerifyEmailResult>

    suspend fun resendVerification(email: String): Result<Unit>

    suspend fun refreshToken(refreshToken: String): Result<AuthToken>

    suspend fun getCurrentUser(): Result<User>

    /** @param everywhere ends every sign-in of the account, not only the one [refreshToken] belongs to */
    suspend fun logout(refreshToken: String, everywhere: Boolean): Result<Unit>
}
