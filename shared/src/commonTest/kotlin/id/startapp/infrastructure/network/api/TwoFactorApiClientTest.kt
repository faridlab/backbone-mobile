package id.startapp.infrastructure.network.api

import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.auth.entity.TwoFactorStatus
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.HttpClientFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** Holds [TwoFactorApiClient] to the requests and answers of the backend's two-factor routes. */
class TwoFactorApiClientTest {

    private var sent = ""
    private val logged = mutableListOf<String>()

    private fun client(body: String, status: HttpStatusCode = HttpStatusCode.OK): TwoFactorApiClient {
        val engine = MockEngine { request ->
            sent = "${request.method.value} ${request.url.encodedPath} ${request.body.toByteArray().decodeToString()}"
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val http = HttpClientFactory.create(engine = engine, log = logged::add)
        return TwoFactorApiClient(http, "https://host.test/api/v1/anywhere")
    }

    private fun assertSent(method: HttpMethod, path: String, body: String = "") =
        assertEquals("${method.value} /api/v1/anywhere$path $body", sent)

    @Test
    fun `reads whether two-factor is on`() = runTest {
        val result = client("""{"enrolled":true,"enrolment_pending":false,"backup_codes_remaining":7}""").status()

        assertSent(HttpMethod.Get, "/mfa")
        assertEquals(TwoFactorStatus(enrolled = true, backupCodesRemaining = 7), result.getOrThrow())
    }

    @Test
    fun `starts enrolment without any proof`() = runTest {
        val result = client("""{"device_id":"d","secret":"SECRETKEY","otpauth_url":"otpauth://totp/x"}""")
            .startEnrolment()

        assertSent(HttpMethod.Post, "/mfa/enrolment")
        assertEquals(TwoFactorSetup("SECRETKEY", "otpauth://totp/x"), result.getOrThrow())
    }

    @Test
    fun `confirms with a code and reads the backup codes`() = runTest {
        val result = client("""{"enrolled":true,"backup_codes":["a1","b2"]}""").confirmEnrolment("123456")

        assertSent(HttpMethod.Post, "/mfa/enrolment/confirm", """{"code":"123456"}""")
        assertEquals(listOf("a1", "b2"), result.getOrThrow())
    }

    @Test
    fun `new backup codes need a current code`() = runTest {
        val result = client("""{"backup_codes":["c3"]}""").newBackupCodes("123456")

        assertSent(HttpMethod.Post, "/mfa/backup-codes/regenerate", """{"code":"123456"}""")
        assertEquals(listOf("c3"), result.getOrThrow())
    }

    @Test
    fun `turns off with a code or a backup code`() = runTest {
        client("""{"enrolled":false}""").turnOff(SecondFactor.AuthenticatorCode("123456")).getOrThrow()
        assertSent(HttpMethod.Post, "/mfa/disable", """{"code":"123456"}""")

        client("""{"enrolled":false}""").turnOff(SecondFactor.BackupCode("a1-b2")).getOrThrow()
        assertSent(HttpMethod.Post, "/mfa/disable", """{"backup_code":"a1-b2"}""")
    }

    @Test
    fun `a refused code is a validation error`() = runTest {
        val body = """{"error":"the code is not valid","code":"MFA_CODE_INVALID"}"""

        val result = client(body, HttpStatusCode.UnprocessableEntity).confirmEnrolment("123456")

        assertIs<NetworkError.ValidationError>(assertIs<Result.Error>(result).error)
    }

    @Test
    fun `an answer that cannot be read is not quoted in the error`() = runTest {
        val result = client("""{"secret":"SECRETKEY"}""").startEnrolment()

        val error = assertIs<Result.Error>(result).error
        assertIs<NetworkError.UnknownError>(error)
        assertFalse("SECRETKEY" in "$error ${error.cause}")
    }

    @Test
    fun `the HTTP log holds nothing of the two-factor routes wherever they are mounted`() = runTest {
        client("""{"secret":"SECRETKEY","otpauth_url":"otpauth://totp/x"}""").startEnrolment()
        client("""{"backup_codes":["backup-9"]}""").newBackupCodes("654321")
        client("""{"enrolled":true,"backup_codes_remaining":1}""").status()

        assertTrue(logged.none { "SECRETKEY" in it || "backup-9" in it || "654321" in it || "/mfa" in it }, "$logged")
    }
}
