package id.startapp.infrastructure.network.api

import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.HttpClientFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Holds [AuthApiClient] to the requests and answers of the backend's public auth routes.
 */
class AuthApiClientTest {

    private var sentBody = ""
    private var sentUrl = ""
    private var sentContentType: ContentType? = null

    private fun clientAnswering(body: String, status: HttpStatusCode = HttpStatusCode.OK): AuthApiClient {
        val engine = MockEngine { request ->
            sentUrl = request.url.toString()
            sentBody = request.body.toByteArray().decodeToString()
            sentContentType = request.body.contentType?.withoutParameters()
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return AuthApiClient(HttpClientFactory.create(engine = engine, log = {}))
    }

    private fun sentJson(): JsonObject {
        assertEquals(ContentType.Application.Json, sentContentType)
        return Json.parseToJsonElement(sentBody).jsonObject
    }

    private fun JsonObject.text(key: String): String? = get(key)?.jsonPrimitive?.content

    @Test
    fun `login sends the credentials as JSON and reads the tokens`() = runTest {
        val client = clientAnswering("""{"access_token":"a","refresh_token":"r","expires_in":900}""")

        val result = client.login("me@example.com", "secret")

        assertEquals("me@example.com", sentJson().text("email"))
        assertEquals("secret", sentJson().text("password"))
        assertIs<Result.Success<LoginResult>>(result)
        val token = assertIs<LoginResult.SignedIn>(result.data).token
        assertEquals("a", token.accessToken)
        assertEquals("r", token.refreshToken)
        assertEquals(900, token.expiresIn)
    }

    @Test
    fun `login reports that a second factor is needed`() = runTest {
        val client = clientAnswering(
            """{"mfa_required":true,"mfa_token":"m","expires_in":300,"methods":["totp","backup_code"]}"""
        )

        val result = client.login("me@example.com", "secret")

        assertIs<Result.Success<LoginResult>>(result)
        assertEquals(LoginResult.TwoFactorRequired(mfaToken = "m", expiresIn = 300), result.data)
    }

    @Test
    fun `login fails when the answer holds neither tokens nor a second step`() = runTest {
        assertIs<Result.Error>(clientAnswering("""{"expires_in":900}""").login("me@example.com", "secret"))
    }

    @Test
    fun `the second step sends exactly one proof with the challenge`() = runTest {
        val client = clientAnswering("""{"access_token":"a","refresh_token":"r","expires_in":900}""")

        assertEquals("a", client.completeMfaLogin("m", SecondFactor.AuthenticatorCode("123456")).getOrThrow().accessToken)
        assertEquals("m", sentJson().text("mfa_token"))
        assertEquals("123456", sentJson().text("code"))
        assertEquals(setOf("mfa_token", "code"), sentJson().keys)

        client.completeMfaLogin("m", SecondFactor.BackupCode("abcd"))
        assertEquals("abcd", sentJson().text("backup_code"))
        assertEquals(setOf("mfa_token", "backup_code"), sentJson().keys)
    }

    @Test
    fun `refresh sends the refresh token as JSON`() = runTest {
        val client = clientAnswering("""{"access_token":"a2","refresh_token":"r2","expires_in":900}""")

        val result = client.refreshToken("r1")

        assertEquals("r1", sentJson().text("refresh_token"))
        assertEquals("a2", result.getOrThrow().accessToken)
    }

    @Test
    fun `refresh reports a refused token as unauthorized for both statuses the backend may use`() = runTest {
        for (status in listOf(HttpStatusCode.BadRequest, HttpStatusCode.Unauthorized)) {
            val result = clientAnswering("""{"error":"Invalid or expired refresh token"}""", status).refreshToken("r1")

            assertIs<NetworkError.Unauthorized>(assertIs<Result.Error>(result).error)
        }
    }

    @Test
    fun `logout sends the refresh token the backend must revoke`() = runTest {
        val result = clientAnswering("""{"message":"Logged out"}""").logout("r1", everywhere = false)

        assertTrue(result.isSuccess)
        assertEquals("r1", sentJson().text("refresh_token"))
        assertEquals("session", sentJson().text("scope"))
    }

    @Test
    fun `logout everywhere asks for every session`() = runTest {
        clientAnswering("""{"message":"Logged out"}""").logout("r1", everywhere = true)

        assertEquals("all", sentJson().text("scope"))
    }

    @Test
    fun `register accepts the flat message answer`() = runTest {
        val client = clientAnswering("""{"message":"Check your inbox"}""", HttpStatusCode.Accepted)

        val result = client.register("me@example.com", "secret", "secret")

        assertEquals("Check your inbox", result.getOrThrow().message)
    }

    @Test
    fun `register passes on the reason of a refusal`() = runTest {
        val client = clientAnswering("""{"error":"Password is too weak"}""", HttpStatusCode.BadRequest)

        val result = client.register("me@example.com", "secret", "secret")

        val error = assertIs<NetworkError.ValidationError>(assertIs<Result.Error>(result).error)
        assertEquals("Password is too weak", error.firstFieldError)
    }

    @Test
    fun `verifyEmail sends the code under the name the backend reads`() = runTest {
        val result = clientAnswering("""{"message":"Email verified"}""").verifyEmail("me@example.com", "123456")

        assertEquals("123456", sentJson().text("code"))
        assertTrue(result.getOrThrow().emailVerified)
    }

    @Test
    fun `requestPasswordReset accepts the flat message answer`() = runTest {
        assertTrue(clientAnswering("""{"message":"Sent"}""").requestPasswordReset("me@example.com").isSuccess)
    }

    @Test
    fun `resetPassword names the address the code was mailed to`() = runTest {
        val result = clientAnswering("""{"message":"Password has been reset"}""")
            .resetPassword("me@example.com", "123456", "new-secret", "new-secret")

        assertTrue(result.isSuccess)
        assertEquals("me@example.com", sentJson().text("email"))
        assertEquals("123456", sentJson().text("token"))
    }

    @Test
    fun `register sends the fields the backend requires`() = runTest {
        clientAnswering("""{"message":"Check your inbox"}""", HttpStatusCode.Accepted)
            .register("me@example.com", "abcdefg1", "abcdefg1")

        assertEquals("me@example.com", sentJson().text("email"))
        assertEquals("abcdefg1", sentJson().text("password"))
        assertEquals("abcdefg1", sentJson().text("confirm_password"))
        // The backend refuses a registration without it.
        assertEquals("true", sentJson().text("accept_terms"))
    }

    @Test
    fun `verification and password reset send exactly what the backend reads`() = runTest {
        val client = clientAnswering("""{"message":"ok"}""")

        client.verifyEmail("me@example.com", "123456")
        assertEquals(setOf("email", "code"), sentJson().keys)

        client.requestPasswordReset("me@example.com")
        assertEquals(setOf("email"), sentJson().keys)

        client.resetPassword("me@example.com", "123456", "abcdefg1", "abcdefg1")
        assertEquals(setOf("email", "token", "new_password", "confirm_password"), sentJson().keys)
    }

    @Test
    fun `a closed registration and a throttled form keep the backend's sentence`() = runTest {
        val closed = clientAnswering("""{"error":"Registration is currently disabled"}""", HttpStatusCode.Forbidden)
            .register("me@example.com", "abcdefg1", "abcdefg1")
        assertIs<NetworkError.Forbidden>(assertIs<Result.Error>(closed).error)

        val throttled = clientAnswering(
            """{"error":"Too many attempts. Please try again later."}""",
            HttpStatusCode.TooManyRequests,
        ).requestPasswordReset("me@example.com")
        val error = assertIs<NetworkError.TooManyRequests>(assertIs<Result.Error>(throttled).error)
        assertEquals("Too many attempts. Please try again later.", error.message)
    }

    @Test
    fun `change password sends the session and both passwords to the auth route`() = runTest {
        val client = clientAnswering("""{"message":"Password has been changed"}""")

        assertTrue(client.changePassword("r1", "old secret", "new secret1", "new secret1").isSuccess)

        assertTrue(sentUrl.endsWith("/api/v1/auth/change-password"), sentUrl)
        assertEquals("r1", sentJson().text("refresh_token"))
        assertEquals("old secret", sentJson().text("current_password"))
        assertEquals("new secret1", sentJson().text("new_password"))
        assertEquals("new secret1", sentJson().text("confirm_password"))
    }

    @Test
    fun `a wrong current password is reported with the reason`() = runTest {
        val client = clientAnswering("""{"error":"Current password is incorrect"}""", HttpStatusCode.BadRequest)

        val error = assertIs<Result.Error>(client.changePassword("r1", "no", "new secret1", "new secret1")).error

        assertEquals(
            "Current password is incorrect",
            assertIs<NetworkError.ValidationError>(error).errors.values.single(),
        )
    }
}
