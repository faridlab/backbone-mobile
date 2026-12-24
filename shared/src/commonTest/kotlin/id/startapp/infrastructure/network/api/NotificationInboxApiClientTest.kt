package id.startapp.infrastructure.network.api

import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.ApiConfig
import id.startapp.infrastructure.network.HttpClientFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ONE_PAGE = """{"success":true,"data":[
    {"id":"n1","type":"info","title":"Private title","message":"Private message","data":{"a":1},"isRead":false,
     "readAt":null,"priority":"normal","actionUrl":"/x/1","actionText":"Open","category":null,
     "createdAt":"2026-01-02T03:04:05.123456Z"},
    {"id":"n2","type":"info","title":"Second","message":"","isRead":true,"createdAt":null}
]}"""

/** Holds [NotificationInboxApiClient] to the requests and answers of the backend's inbox routes. */
class NotificationInboxApiClientTest {

    private val requests = mutableListOf<Pair<HttpMethod, String>>()
    private val logged = mutableListOf<String>()

    private fun client(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        baseUrl: String = ApiConfig.baseUrl,
    ): NotificationInboxApiClient {
        val engine = MockEngine { request ->
            requests += request.method to request.url.toString()
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return NotificationInboxApiClient(HttpClientFactory.create(engine = engine, log = logged::add), baseUrl)
    }

    private fun <T> Result<T>.data() = assertIs<Result.Success<T>>(this).data

    private fun <T> Result<T>.error() = assertIs<Result.Error>(this).error

    @Test
    fun `a page is asked for by number and size and its rows are read`() = runTest {
        val items = client(ONE_PAGE).list(page = 2, limit = 20).data()

        assertEquals(HttpMethod.Get to "${ApiConfig.baseUrl}/notifications/me?page=2&limit=20", requests.single())
        assertEquals(listOf("n1", "n2"), items.map { it.id })
        assertEquals("Private title", items[0].title)
        assertEquals("Private message", items[0].message)
        assertFalse(items[0].isRead)
        assertEquals("2026-01-02T03:04:05.123456Z", items[0].createdAt)
        assertTrue(items[1].isRead)
        assertNull(items[1].createdAt)
    }

    @Test
    fun `the unread count is read from its own route`() = runTest {
        val count = client("""{"success":true,"data":{"count":7}}""").unreadCount().data()

        assertEquals(7L, count)
        assertEquals(HttpMethod.Get to "${ApiConfig.baseUrl}/notifications/me/unread-count", requests.single())
    }

    @Test
    fun `marking one and all read are posts`() = runTest {
        val client = client("""{"success":true,"data":{}}""")

        client.markRead("n1").data()
        client.markAllRead().data()

        assertEquals(
            listOf(
                HttpMethod.Post to "${ApiConfig.baseUrl}/notifications/n1/read",
                HttpMethod.Post to "${ApiConfig.baseUrl}/notifications/me/read-all",
            ),
            requests,
        )
    }

    @Test
    fun `the service chooses where the routes are mounted`() = runTest {
        client("""{"success":true,"data":{"count":0}}""", baseUrl = "https://host.test/api/v1/identity")
            .unreadCount().data()

        assertEquals("https://host.test/api/v1/identity/notifications/me/unread-count", requests.single().second)
    }

    @Test
    fun `refusals keep their kind`() = runTest {
        val missing = client("""{"success":false}""", HttpStatusCode.NotFound).list(1, 20).error()
        val expired = client("""{"success":false}""", HttpStatusCode.Unauthorized).markRead("n1").error()

        assertIs<NetworkError.NotFound>(missing)
        assertIs<NetworkError.Unauthorized>(expired)
    }

    @Test
    fun `no notification text reaches the log`() = runTest {
        client(ONE_PAGE).list(1, 20).data()

        assertTrue(logged.none { "Private" in it })
    }

    @Test
    fun `an answer that cannot be read is reported without its text`() = runTest {
        val error = client("""{"success":true,"data":[{"title":"Private title","message":""")
            .list(1, 20).error()

        assertFalse("Private" in error.toString())
        assertFalse("Private" in error.cause?.toString().orEmpty())
        assertTrue(logged.none { "Private" in it })
    }
}
