package id.startapp.infrastructure.network

import kotlin.test.assertIs
import id.startapp.domain.types.NetworkError
import id.startapp.domain.auth.entity.AuthToken
import id.startapp.infrastructure.events.AppEvent
import id.startapp.infrastructure.events.AppEventBus
import id.startapp.infrastructure.network.api.AuthApiClient
import id.startapp.infrastructure.repository.FakeTokenStorage
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpResponseData
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The authenticated client together with the token refresh, against a backend that accepts only
 * the access token "fresh".
 */
class AuthenticatedHttpClientTest {

    private val staleToken = AuthToken("stale", "refresh-1", expiresIn = 900)
    private val storage = FakeTokenStorage().apply { storedToken = staleToken }
    private val logged = mutableListOf<String>()
    private val events = mutableListOf<AppEvent>()
    private var refreshCalls = 0
    private var answerRefresh: MockRequestHandleScope.() -> HttpResponseData = {
        json("""{"access_token":"fresh","refresh_token":"refresh-2","expires_in":900}""")
    }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun TestScope.client(): HttpClient {
        val engine = MockEngine { request ->
            when {
                request.url.toString() == ApiConfig.Auth.REFRESH -> {
                    refreshCalls++
                    answerRefresh()
                }
                request.headers[HttpHeaders.Authorization] == "Bearer fresh" -> json("""{"ok":true}""")
                else -> json("""{"error":"refused"}""", HttpStatusCode.Unauthorized)
            }
        }
        val bus = AppEventBus()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { bus.events.toList(events) }
        val refreshClient = AuthApiClient(HttpClientFactory.create(engine = engine, log = logged::add))
        return HttpClientFactory.create(
            tokenStorage = storage,
            tokenRefreshProvider = DefaultTokenRefreshProvider(refreshClient, storage),
            appEventBus = bus,
            engine = engine,
            log = logged::add,
        )
    }

    private suspend fun HttpClient.getOrders(): Result<HttpResponse> =
        runCatching { get("${ApiConfig.baseUrl}/orders") }

    @Test
    fun `refreshes a refused token that still looks valid on the device and retries`() = runTest {
        val response = client().getOrders().getOrThrow()

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("fresh", storage.storedToken?.accessToken)
        assertEquals("refresh-2", storage.storedToken?.refreshToken)
    }

    @Test
    fun `refreshes once for requests that are refused at the same time`() = runTest {
        val client = client()

        val responses = List(5) { async { client.getOrders() } }.awaitAll()

        assertTrue(responses.all { it.isSuccess })
        assertEquals(1, refreshCalls)
    }

    @Test
    fun `keeps the session when the refresh cannot reach the server`() = runTest {
        answerRefresh = { throw IOException("offline") }

        assertTrue(client().getOrders().isFailure)

        assertEquals(staleToken, storage.storedToken)
        assertEquals(emptyList(), events)
    }

    @Test
    fun `keeps the session when the refresh fails for another reason than a refused token`() = runTest {
        val statuses = listOf(
            HttpStatusCode.InternalServerError,
            HttpStatusCode.ServiceUnavailable,
            HttpStatusCode.TooManyRequests,
            HttpStatusCode.UnprocessableEntity,
        )
        for (status in statuses) {
            answerRefresh = { json("""{"error":"later"}""", status) }

            assertTrue(client().getOrders().isFailure)

            assertEquals(staleToken, storage.storedToken, "after $status")
        }
        assertEquals(emptyList(), events)
    }

    @Test
    fun `ends the session when the refresh endpoint refuses the token`() = runTest {
        for (status in listOf(HttpStatusCode.BadRequest, HttpStatusCode.Unauthorized)) {
            storage.storedToken = staleToken
            events.clear()
            answerRefresh = { json("""{"error":"Invalid or expired refresh token"}""", status) }

            assertTrue(client().getOrders().isFailure)

            assertNull(storage.storedToken, "after $status")
            assertEquals(listOf<AppEvent>(AppEvent.SessionExpired), events)
        }
    }

    @Test
    fun `a refused login leaves the stored session alone`() = runTest {
        AuthApiClient(client()).login("me@example.com", "wrong")

        assertEquals(0, refreshCalls)
        assertEquals(staleToken, storage.storedToken)
        assertEquals(emptyList(), events)
    }

    @Test
    fun `the log shows requests without the access token`() = runTest {
        client().post("${ApiConfig.baseUrl}/orders") {
            contentType(ContentType.Application.Json)
            setBody("""{"note":"ring twice"}""")
        }

        val log = logged.joinToString("\n")
        assertTrue("ring twice" in log, "ordinary bodies stay in the debug log")
        assertFalse("Bearer" in log)
    }

    @Test
    fun `the log holds nothing of auth requests`() = runTest {
        val client = client()
        AuthApiClient(client).login("me@example.com", "hunter2")
        client.getOrders()

        val log = logged.joinToString("\n")
        for (secret in listOf("hunter2", "refresh-1", "refresh-2", "stale", "fresh")) {
            assertFalse(secret in log, "$secret was logged")
        }
    }

    @Test
    fun `a refused change of password neither refreshes nor ends the session`() = runTest {
        val api = AuthApiClient(client())

        val result = api.changePassword("refresh-1", "old", "newSecret1", "newSecret1")

        assertIs<NetworkError.Unauthorized>(assertIs<id.startapp.domain.types.Result.Error>(result).error)
        assertEquals(0, refreshCalls)
        assertEquals(staleToken, storage.storedToken)
        assertTrue(events.isEmpty())
        assertTrue(logged.none { "newSecret1" in it || "refresh-1" in it })
    }

    @Test
    fun `two-factor routes mounted under the auth path still carry the session`() = runTest {
        storage.storedToken = AuthToken("fresh", "refresh-1", expiresIn = 900)

        val response = client().get("${ApiConfig.baseUrl}/auth/mfa")

        assertEquals(HttpStatusCode.OK, response.status)
    }
}
