package id.startapp.infrastructure.network

import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class HandleApiErrorTest {

    private suspend fun errorFor(
        status: HttpStatusCode,
        body: String,
        retryAfter: String? = null,
    ): NetworkError {
        val headers = if (retryAfter == null) headersOf() else headersOf("Retry-After", retryAfter)
        val client = HttpClient(MockEngine { respond(body, status, headers) })
        return handleApiError(client.get("http://localhost/api/v1/items"))
    }

    private suspend fun validationErrors(body: String): Map<String, String> =
        assertIs<NetworkError.ValidationError>(errorFor(HttpStatusCode.UnprocessableEntity, body)).errors

    @Test
    fun `violations become field errors keyed by path`() = runTest {
        val errors = validationErrors(
            """
            {"success":false,"error":"validation failed: 2 rules","violations":[
              {"path":"title","code":"too_long","params":{"max":255},"message":"Title is too long"},
              {"path":"lines/3/amount","code":"required","message":"Amount is required"}]}
            """.trimIndent()
        )
        assertEquals(
            mapOf("title" to "Title is too long", "lines/3/amount" to "Amount is required"),
            errors,
        )
    }

    @Test
    fun `a message containing quotes and braces survives`() = runTest {
        val errors = validationErrors(
            """{"error":"x","violations":[{"path":"name","code":"c","message":"Use \"A\" not {B}"}]}"""
        )
        assertEquals(mapOf("name" to "Use \"A\" not {B}"), errors)
    }

    @Test
    fun `violations on one field are joined and a rule on the whole record is general`() = runTest {
        val errors = validationErrors(
            """
            {"error":"x","violations":[
              {"path":"name","code":"a","message":"Too short"},
              {"path":"name","code":"b","message":"Already taken"},
              {"path":"","code":"unbalanced","message":"Lines do not balance"}]}
            """.trimIndent()
        )
        assertEquals(
            mapOf("name" to "Too short; Already taken", "general" to "Lines do not balance"),
            errors,
        )
    }

    @Test
    fun `a flat error or message from an auth endpoint is a general error`() = runTest {
        assertEquals(mapOf("general" to "Code expired"), validationErrors("""{"error":"Code expired"}"""))
        assertEquals(mapOf("general" to "Code expired"), validationErrors("""{"message":"Code expired"}"""))
    }

    @Test
    fun `a body that is not JSON is kept as a general error`() = runTest {
        assertEquals(mapOf("general" to "Bad Request"), validationErrors("Bad Request"))
    }

    @Test
    fun `429 with a flat error is too many requests with its sentence`() = runTest {
        val error = errorFor(HttpStatusCode.TooManyRequests, """{"error":"Too many attempts."}""", "30")
        assertEquals(NetworkError.TooManyRequests(30, "Too many attempts."), error)
    }

    @Test
    fun `429 without a Retry-After header waits until the reset time in the body`() = runTest {
        val resetAt = Clock.System.now().epochSeconds + 60
        val error = errorFor(
            HttpStatusCode.TooManyRequests,
            """{"allowed":false,"remaining":0,"reset_at":$resetAt,"message":null}""",
        )
        assertTrue(assertIs<NetworkError.TooManyRequests>(error).retryAfterSeconds in 50..60)
    }

    @Test
    fun `apiCall lets cancellation through instead of reporting a failure`() = runTest {
        assertFailsWith<CancellationException> {
            apiCall<Unit> { throw CancellationException("screen closed") }
        }
    }

    @Test
    fun `apiCall still turns other exceptions into an error result`() = runTest {
        assertIs<Result.Error>(apiCall<Unit> { error("boom") })
    }
}
