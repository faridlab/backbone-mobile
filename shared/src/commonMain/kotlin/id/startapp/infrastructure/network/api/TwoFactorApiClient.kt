package id.startapp.infrastructure.network.api

import id.startapp.domain.auth.TwoFactorSettings
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.auth.entity.TwoFactorStatus
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.apiCall
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The self-service two-factor routes of the backend's identity module.
 *
 * @property baseUrl where the service mounts them, so that they answer at `baseUrl/mfa`
 */
class TwoFactorApiClient(
    private val httpClient: HttpClient,
    private val baseUrl: String,
) : TwoFactorSettings {

    override suspend fun status(): Result<TwoFactorStatus> = apiCall {
        httpClient.get("$baseUrl/mfa").readSensitive<StatusResponse>()
            .let { TwoFactorStatus(it.enrolled, it.backupCodesRemaining) }
    }

    override suspend fun startEnrolment(): Result<TwoFactorSetup> = apiCall {
        httpClient.post("$baseUrl/mfa/enrolment").readSensitive<TwoFactorSetupResponse>().toSetup()
    }

    override suspend fun confirmEnrolment(code: String): Result<List<String>> =
        backupCodes("$baseUrl/mfa/enrolment/confirm", code)

    override suspend fun newBackupCodes(code: String): Result<List<String>> =
        backupCodes("$baseUrl/mfa/backup-codes/regenerate", code)

    override suspend fun turnOff(factor: SecondFactor): Result<Unit> = apiCall {
        httpClient.post("$baseUrl/mfa/disable") {
            contentType(ContentType.Application.Json)
            setBody(
                ProofDto(
                    code = (factor as? SecondFactor.AuthenticatorCode)?.value,
                    backupCode = (factor as? SecondFactor.BackupCode)?.value,
                ),
            )
        }
        Unit
    }

    private suspend fun backupCodes(url: String, code: String): Result<List<String>> = apiCall {
        httpClient.post(url) {
            contentType(ContentType.Application.Json)
            setBody(ProofDto(code = code))
        }.readSensitive<BackupCodesResponse>().backupCodes
    }
}

@Serializable
internal data class TwoFactorSetupResponse(
    val secret: String,
    @SerialName("otpauth_url")
    val otpauthUrl: String,
) {
    fun toSetup() = TwoFactorSetup(secret, otpauthUrl)
}

@Serializable
private data class StatusResponse(
    val enrolled: Boolean,
    @SerialName("backup_codes_remaining")
    val backupCodesRemaining: Int,
)

@Serializable
private data class BackupCodesResponse(
    @SerialName("backup_codes")
    val backupCodes: List<String>,
)

/** Exactly one of the two is set: the client leaves out nulls. */
@Serializable
private data class ProofDto(
    val code: String? = null,
    @SerialName("backup_code")
    val backupCode: String? = null,
)
