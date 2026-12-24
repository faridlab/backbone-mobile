package id.startapp.domain.auth.repository

import id.startapp.domain.auth.entity.AuthToken
import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.auth.entity.RegisterResult
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.auth.entity.User
import id.startapp.domain.auth.entity.VerifyEmailResult
import id.startapp.domain.types.Result

/**
 * Repository interface for authentication operations.
 *
 * This interface defines the contract for authentication-related operations
 * including login, logout, token refresh, and user management.
 */
interface AuthRepository {

    /**
     * Authenticate a user with email and password.
     *
     * @param email User's email address
     * @param password User's password
     * @return Result containing the session, or the second step the account asks for
     */
    suspend fun login(email: String, password: String): Result<LoginResult>

    /**
     * Finish a sign-in that answered [LoginResult.TwoFactorRequired].
     *
     * @param mfaToken The token the password step answered with
     * @param factor An authenticator code or a backup code
     * @return Result containing the new session's token
     */
    suspend fun completeMfaLogin(mfaToken: String, factor: SecondFactor): Result<AuthToken>

    /** Start the enrolment a sign-in that answered [LoginResult.TwoFactorSetupRequired] is held for. */
    suspend fun startTwoFactorEnrolment(mfaToken: String): Result<TwoFactorSetup>

    /**
     * Confirm that enrolment, which also signs in.
     *
     * @return the backup codes, which are not answered again
     */
    suspend fun confirmTwoFactorEnrolment(mfaToken: String, code: String): Result<List<String>>

    /**
     * Authenticate a user with OAuth provider.
     *
     * @param provider OAuth provider (e.g., "google", "apple")
     * @param token OAuth token from the provider
     * @return Result containing AuthToken on success
     */
    suspend fun loginWithOAuth(provider: String, token: String): Result<AuthToken>

    /**
     * Sign out on this device.
     *
     * Ends this session on the server if it can be reached, and clears what is stored here either way.
     *
     * @return Result indicating success or failure
     */
    suspend fun logout(): Result<Unit>

    /**
     * End every session of the account on the server, this one included. Nothing stored here is
     * cleared except the token, and only after the server confirmed; [logout] does the rest.
     *
     * @return [id.startapp.domain.types.NetworkError.Unauthorized] when this session had already
     * ended, so nothing could be asked of the server
     */
    suspend fun endAllSessions(): Result<Unit>

    /**
     * Refresh the access token using the refresh token.
     *
     * @return Result containing new AuthToken on success
     */
    suspend fun refreshToken(): Result<AuthToken>

    /**
     * Get the currently authenticated user.
     *
     * @return Result containing User on success
     */
    suspend fun getCurrentUser(): Result<User>

    /**
     * Check if a user is currently signed in.
     *
     * @return true if a session is stored, also when its access token is due for a refresh
     */
    suspend fun isAuthenticated(): Boolean

    /**
     * Get the stored auth token without making a network request.
     *
     * @return AuthToken if available, null otherwise
     */
    suspend fun getStoredToken(): AuthToken?

    /**
     * Register a new user.
     *
     * Backend automatically sends verification email on success.
     * Does not return auth tokens — user must verify email first.
     * Username is auto-derived from email.
     *
     * @param email User's email address (also used as username)
     * @param password User's password
     * @param confirmPassword Password confirmation
     * @return Result containing RegisterResult on success
     */
    suspend fun register(
        email: String,
        password: String,
        confirmPassword: String
    ): Result<RegisterResult>

    /**
     * Verify email with OTP token.
     *
     * @param email User's email address
     * @param verificationToken The 6-digit OTP code
     * @return Result containing VerifyEmailResult on success
     */
    suspend fun verifyEmail(
        email: String,
        verificationToken: String
    ): Result<VerifyEmailResult>

    /**
     * Resend verification email.
     *
     * @param email User's email address
     * @return Result indicating success or failure
     */
    suspend fun resendVerification(email: String): Result<Unit>

    /**
     * Change the signed-in person's password. This session stays signed in; the server ends the
     * account's others.
     *
     * @return [id.startapp.domain.types.NetworkError.Unauthorized] when the server does not accept
     * this session
     */
    suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit>

    /**
     * Request a password reset email.
     *
     * @param email User's email address
     * @return Result indicating success or failure
     */
    suspend fun requestPasswordReset(email: String): Result<Unit>

    /**
     * Reset password with a token.
     *
     * @param email The address the token was mailed to
     * @param token Password reset token
     * @param newPassword New password
     * @param confirmPassword Password confirmation (must match newPassword)
     * @return Result indicating success or failure
     */
    suspend fun resetPassword(
        email: String,
        token: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit>
}
