package id.startapp.infrastructure.network.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.SerializationException
import id.startapp.domain.types.NetworkError
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.auth.entity.AuthToken
import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.auth.entity.RegisterResult
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.User
import id.startapp.domain.auth.entity.UserRole
import id.startapp.domain.auth.entity.VerifyEmailResult
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.ApiConfig
import id.startapp.infrastructure.network.apiCall
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * API client for authentication operations.
 */
class AuthApiClient(
    private val httpClient: HttpClient
) : AuthApi {

    /**
     * Login with email and password.
     *
     * @param email User's email
     * @param password User's password
     * @return Result containing the session, or the second step the account asks for
     */
    override suspend fun login(email: String, password: String): Result<LoginResult> {
        return apiCall {
            try {
                val response = httpClient.post(ApiConfig.Auth.LOGIN) {
                    contentType(ContentType.Application.Json)
                    setBody(LoginRequestDto(email = email, password = password))
                }
                response.body<LoginResponse>().toLoginResult()
            } catch (e: NetworkError.Forbidden) {
                // A policy holds the sign-in until two-factor is set up, and says so with a 403.
                enrolmentChallenge(e.errorBody) ?: throw e
            }
        }
    }

    override suspend fun startTwoFactorEnrolment(mfaToken: String): Result<TwoFactorSetup> {
        return apiCall {
            httpClient.post(ApiConfig.Auth.LOGIN_MFA_ENROLMENT) {
                contentType(ContentType.Application.Json)
                setBody(MfaEnrolmentRequestDto(mfaToken))
            }.readSensitive<TwoFactorSetupResponse>().toSetup()
        }
    }

    override suspend fun confirmTwoFactorEnrolment(mfaToken: String, code: String): Result<EnrolledSignIn> {
        return apiCall {
            val response = httpClient.post(ApiConfig.Auth.LOGIN_MFA_ENROLMENT_CONFIRM) {
                contentType(ContentType.Application.Json)
                setBody(MfaEnrolmentConfirmRequestDto(mfaToken, code))
            }.readSensitive<EnrolmentTokensResponse>()
            EnrolledSignIn(
                AuthToken.fromResponse(response.accessToken, response.refreshToken, response.expiresIn),
                response.backupCodes,
            )
        }
    }

    /**
     * Send the second factor. The answer carries tokens exactly as login does.
     *
     * @param mfaToken The token the password step answered with
     * @param factor An authenticator code or a backup code
     */
    override suspend fun completeMfaLogin(mfaToken: String, factor: SecondFactor): Result<AuthToken> {
        return apiCall {
            val response = httpClient.post(ApiConfig.Auth.LOGIN_MFA) {
                contentType(ContentType.Application.Json)
                setBody(
                    MfaLoginRequestDto(
                        mfaToken = mfaToken,
                        code = (factor as? SecondFactor.AuthenticatorCode)?.value,
                        backupCode = (factor as? SecondFactor.BackupCode)?.value
                    )
                )
            }
            response.body<LoginResponse>().toAuthToken()
        }
    }

    /**
     * Register a new user.
     *
     * Sends JSON body matching backend RegistrationRequestPayload.
     * Backend automatically sends verification email on success.
     * Username (first_name) is auto-derived from the email prefix.
     *
     * @param email User's email (also used as username)
     * @param password User's password
     * @param confirmPassword Password confirmation
     * @return Result containing RegisterResult on success
     */
    override suspend fun register(
        email: String,
        password: String,
        confirmPassword: String
    ): Result<RegisterResult> {
        val username = email.substringBefore("@")
        return apiCall {
            val response = httpClient.post(ApiConfig.Auth.REGISTER) {
                contentType(ContentType.Application.Json)
                setBody(
                    RegisterRequestDto(
                        email = email,
                        password = password,
                        confirmPassword = confirmPassword,
                        firstName = username,
                        lastName = username,
                        acceptTerms = true
                    )
                )
            }
            RegisterResult(email = email, message = response.body<MessageResponse>().message)
        }
    }

    /**
     * Verify email with OTP token.
     *
     * @param email User's email address
     * @param verificationToken The 6-digit OTP code
     * @return Result containing VerifyEmailResult on success
     */
    override suspend fun verifyEmail(
        email: String,
        verificationToken: String
    ): Result<VerifyEmailResult> {
        return apiCall {
            httpClient.post(ApiConfig.Auth.VERIFY_EMAIL) {
                contentType(ContentType.Application.Json)
                setBody(
                    VerifyEmailRequestDto(
                        email = email,
                        code = verificationToken
                    )
                )
            }
            // The answer is only a message; any refusal has already been turned into an error.
            VerifyEmailResult(emailVerified = true)
        }
    }

    /**
     * Resend verification email.
     *
     * @param email User's email address
     * @return Result indicating success or failure
     */
    override suspend fun resendVerification(email: String): Result<Unit> {
        return apiCall {
            httpClient.post(ApiConfig.Auth.RESEND_VERIFICATION) {
                contentType(ContentType.Application.Json)
                setBody(
                    ResendVerificationRequestDto(email = email)
                )
            }
            Unit
        }
    }

    /**
     * Refresh the access token.
     *
     * @param refreshToken The refresh token
     * @return Result containing AuthToken on success
     */
    override suspend fun refreshToken(refreshToken: String): Result<AuthToken> {
        return apiCall {
            val response = httpClient.post(ApiConfig.Auth.REFRESH) {
                contentType(ContentType.Application.Json)
                setBody(RefreshTokenRequestDto(refreshToken = refreshToken))
            }
            response.body<LoginResponse>().toAuthToken()
        }
    }

    /**
     * Get the current authenticated user.
     *
     * @return Result containing User on success
     */
    override suspend fun getCurrentUser(): Result<User> {
        return apiCall {
            val response = httpClient.get(ApiConfig.Auth.ME)
            response.body<UserResponse>().toDomain()
        }
    }

    /**
     * Logout the current user.
     *
     * A backend older than the `scope` field ignores it and ends every session either way.
     *
     * @param refreshToken Names the session to end, and its owner
     * @param everywhere ends all of the owner's sessions
     * @return Result indicating success or failure
     */
    override suspend fun logout(refreshToken: String, everywhere: Boolean): Result<Unit> {
        return apiCall {
            httpClient.post(ApiConfig.Auth.LOGOUT) {
                contentType(ContentType.Application.Json)
                setBody(LogoutRequestDto(refreshToken, scope = if (everywhere) "all" else "session"))
            }
            Unit
        }
    }

    override suspend fun changePassword(
        refreshToken: String,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit> {
        return apiCall {
            httpClient.post(ApiConfig.Auth.CHANGE_PASSWORD) {
                contentType(ContentType.Application.Json)
                setBody(
                    ChangePasswordRequestDto(refreshToken, currentPassword, newPassword, confirmPassword)
                )
            }
            Unit
        }
    }

    /**
     * Request a password reset OTP email.
     *
     * Backend always returns success to prevent email enumeration.
     *
     * @param email User's email address
     * @return Result indicating success or failure
     */
    override suspend fun requestPasswordReset(email: String): Result<Unit> {
        return apiCall {
            httpClient.post(ApiConfig.Auth.FORGOT_PASSWORD) {
                contentType(ContentType.Application.Json)
                setBody(ForgotPasswordRequestDto(email = email))
            }
            Unit
        }
    }

    /**
     * Reset password with OTP token and new password.
     *
     * @param email The address the code was mailed to; the backend redeems the code only for it
     * @param token The 6-digit OTP code from email
     * @param newPassword The new password
     * @param confirmPassword Password confirmation
     * @return Result indicating success or failure
     */
    override suspend fun resetPassword(
        email: String,
        token: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit> {
        return apiCall {
            httpClient.post(ApiConfig.Auth.RESET_PASSWORD) {
                contentType(ContentType.Application.Json)
                setBody(
                    ResetPasswordRequestDto(
                        email = email,
                        token = token,
                        newPassword = newPassword,
                        confirmPassword = confirmPassword
                    )
                )
            }
            Unit
        }
    }
}

// ── Request DTOs ─────────────────────────────────────────────────────────────

@Serializable
private data class LoginRequestDto(
    val email: String,
    val password: String
)

@Serializable
private data class MfaLoginRequestDto(
    @SerialName("mfa_token")
    val mfaToken: String,
    // Exactly one of the two is sent: the client leaves out nulls.
    val code: String? = null,
    @SerialName("backup_code")
    val backupCode: String? = null
)

@Serializable
private data class RefreshTokenRequestDto(
    @SerialName("refresh_token")
    val refreshToken: String
)

@Serializable
private data class ChangePasswordRequestDto(
    @SerialName("refresh_token")
    val refreshToken: String,
    @SerialName("current_password")
    val currentPassword: String,
    @SerialName("new_password")
    val newPassword: String,
    @SerialName("confirm_password")
    val confirmPassword: String
)

@Serializable
private data class LogoutRequestDto(
    @SerialName("refresh_token")
    val refreshToken: String,
    val scope: String
)

@Serializable
private data class RegisterRequestDto(
    val email: String,
    val password: String,
    @SerialName("confirm_password")
    val confirmPassword: String,
    @SerialName("first_name")
    val firstName: String,
    @SerialName("last_name")
    val lastName: String,
    @SerialName("accept_terms")
    val acceptTerms: Boolean
)

@Serializable
private data class VerifyEmailRequestDto(
    val email: String,
    val code: String
)

@Serializable
private data class ResendVerificationRequestDto(
    val email: String
)

@Serializable
private data class ForgotPasswordRequestDto(
    val email: String
)

@Serializable
private data class ResetPasswordRequestDto(
    val email: String,
    val token: String,
    @SerialName("new_password")
    val newPassword: String,
    @SerialName("confirm_password")
    val confirmPassword: String
)

@Serializable
private data class MfaEnrolmentRequestDto(
    @SerialName("mfa_token")
    val mfaToken: String
)

@Serializable
private data class MfaEnrolmentConfirmRequestDto(
    @SerialName("mfa_token")
    val mfaToken: String,
    val code: String
)

// ── Response DTOs ────────────────────────────────────────────────────────────

@Serializable
private data class EnrolmentTokensResponse(
    @SerialName("access_token")
    val accessToken: String,
    @SerialName("refresh_token")
    val refreshToken: String,
    @SerialName("expires_in")
    val expiresIn: Long,
    @SerialName("backup_codes")
    val backupCodes: List<String>
)

private const val ENROLMENT_REQUIRED_CODE = "MFA_ENROLMENT_REQUIRED"

@Serializable
private data class EnrolmentChallengeDto(
    val code: String,
    @SerialName("mfa_token")
    val mfaToken: String,
    @SerialName("expires_in")
    val expiresIn: Long
)

private val challengeJson = Json { ignoreUnknownKeys = true }

/** The challenge in the body of a 403, or null when the refusal is another one. */
private fun enrolmentChallenge(body: String?): LoginResult.TwoFactorSetupRequired? {
    val challenge = try {
        challengeJson.decodeFromString<EnrolmentChallengeDto>(body.orEmpty())
    } catch (_: SerializationException) {
        // Not this refusal; the caller keeps the error it has.
        return null
    }
    if (challenge.code != ENROLMENT_REQUIRED_CODE) return null
    return LoginResult.TwoFactorSetupRequired(challenge.mfaToken, challenge.expiresIn)
}

@Serializable
private data class MessageResponse(
    val message: String
)

/**
 * Answer of login and refresh: the tokens, or for an account with two-factor sign-in
 * `mfa_required` and an `mfa_token` instead of them.
 */
@Serializable
private data class LoginResponse(
    @SerialName("access_token")
    val accessToken: String? = null,
    @SerialName("refresh_token")
    val refreshToken: String? = null,
    @SerialName("expires_in")
    val expiresIn: Long,
    @SerialName("token_type")
    val tokenType: String = "Bearer",
    @SerialName("mfa_required")
    val mfaRequired: Boolean = false,
    @SerialName("mfa_token")
    val mfaToken: String? = null
) {
    fun toLoginResult(): LoginResult =
        if (mfaRequired && mfaToken != null) {
            LoginResult.TwoFactorRequired(mfaToken = mfaToken, expiresIn = expiresIn)
        } else {
            LoginResult.SignedIn(toAuthToken())
        }

    fun toAuthToken(): AuthToken = AuthToken.fromResponse(
        accessToken = requireNotNull(accessToken) { "The answer carries no access token" },
        refreshToken = requireNotNull(refreshToken) { "The answer carries no refresh token" },
        expiresIn = expiresIn,
        tokenType = tokenType
    )
}

@Serializable
private data class UserResponse(
    val id: String,
    val username: String,
    val email: String,
    @SerialName("full_name")
    val fullName: String? = null,
    @SerialName("avatar_url")
    val avatarUrl: String? = null,
    val role: String? = null,
    @SerialName("is_active")
    val isActive: Boolean = true,
    @SerialName("email_verified")
    val emailVerified: Boolean = false,
    /** Left out by services that send no list, which is not the same as an empty one. */
    val permissions: List<String>? = null
) {
    fun toDomain(): User {
        return User(
            id = id,
            username = username,
            email = email,
            fullName = fullName,
            avatarUrl = avatarUrl,
            role = when (role?.lowercase()) {
                "admin" -> UserRole.ADMIN
                "moderator" -> UserRole.MODERATOR
                "super_admin" -> UserRole.SUPER_ADMIN
                else -> UserRole.USER
            },
            isActive = isActive,
            emailVerified = emailVerified,
            permissions = permissions
        )
    }
}
