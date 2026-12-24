package id.startapp.infrastructure.network.api

import id.startapp.domain.auth.entity.AuthToken
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.ApiConfig
import id.startapp.infrastructure.network.apiCall
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The second step of a sign-in: a code, or the enrolment a policy requires first. */
internal class SecondFactorApiClient(
    private val httpClient: HttpClient
) : SecondFactorApi {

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
}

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
