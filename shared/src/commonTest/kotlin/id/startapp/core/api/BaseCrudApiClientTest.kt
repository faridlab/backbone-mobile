package id.startapp.core.api

import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.RetryConfig
import id.startapp.infrastructure.network.handleApiError
import id.startapp.infrastructure.pagination.BackendPaginatedResponse
import id.startapp.infrastructure.pagination.BackendSingleResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.milliseconds

class BaseCrudApiClientTest {

    @Serializable
    private data class Item(val id: String, val name: String, val notes: String? = null)

    @Serializable
    private data class NewItem(val name: String, val priority: Int = 1)

    // Same shape as a generated client, with short retry delays.
    private class ItemApiClient(httpClient: HttpClient) :
        BaseCrudApiClient<Item>(httpClient, "http://localhost") {
        override val basePath = "$baseUrl/api/v1/items"
        override val retryConfig =
            RetryConfig(maxAttempts = 3, initialDelay = 1.milliseconds, maxDelay = 2.milliseconds)

        override suspend fun deserializeOne(response: HttpResponse): Item =
            response.body<BackendSingleResponse<Item>>().data

        override suspend fun deserializeList(response: HttpResponse): BackendPaginatedResponse<Item> =
            response.body()
    }

    private val requests = mutableListOf<HttpRequestData>()

    private fun api(body: String, status: HttpStatusCode = HttpStatusCode.OK): ItemApiClient {
        val engine = MockEngine { request ->
            requests += request
            respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
        }
        return ItemApiClient(
            HttpClient(engine) {
                install(HttpTimeout)
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) }
                HttpResponseValidator {
                    validateResponse { if (!it.status.isSuccess()) throw handleApiError(it) }
                }
            }
        )
    }

    private fun sentBody(): String {
        val content = assertIs<TextContent>(requests.single().body)
        assertEquals(ContentType.Application.Json, content.contentType)
        return content.text
    }

    private val itemBody = """{"success":true,"data":{"id":"1","name":"a"}}"""

    @Test
    fun `create posts the input to the collection and returns the stored entity`() = runTest {
        val result = api(itemBody, HttpStatusCode.Created).create(NewItem("a"))

        assertEquals(Result.Success(Item("1", "a")), result)
        assertEquals(HttpMethod.Post, requests.single().method)
        assertEquals("/api/v1/items", requests.single().url.encodedPath)
        assertEquals("""{"name":"a","priority":1}""", sentBody())
    }

    @Test
    fun `writes carry the idempotency key only when there is one`() = runTest {
        val api = api(itemBody)
        api.create(NewItem("a"), idempotencyKey = "k1")
        api.update("1", Item("1", "a"), idempotencyKey = "k2")
        api.patch("1", buildJsonObject { put("name", "a") }, idempotencyKey = "k3")
        api.delete("1", idempotencyKey = "k4")
        api.create(NewItem("a"))

        assertEquals(listOf("k1", "k2", "k3", "k4", null), requests.map { it.headers["Idempotency-Key"] })
    }

    @Test
    fun `create is sent once even when the server fails`() = runTest {
        val result = api("{}", HttpStatusCode.ServiceUnavailable).create(NewItem("a"))

        assertIs<NetworkError.ServerError>(assertIs<Result.Error>(result).error)
        assertEquals(1, requests.size)
    }

    @Test
    fun `update puts the entity on its id and retries a server failure`() = runTest {
        api(itemBody).update("1", Item("1", "a"))
        assertEquals(HttpMethod.Put, requests.single().method)
        assertEquals("/api/v1/items/1", requests.single().url.encodedPath)
        assertEquals("""{"id":"1","name":"a"}""", sentBody())

        requests.clear()
        api("{}", HttpStatusCode.ServiceUnavailable).update("1", Item("1", "a"))
        assertEquals(3, requests.size)
    }

    @Test
    fun `patch sends only the named fields and keeps an explicit null`() = runTest {
        val fields = buildJsonObject {
            put("name", "b")
            put("notes", JsonNull)
        }
        assertEquals(Result.Success(Item("1", "a")), api(itemBody).patch("1", fields))

        assertEquals(HttpMethod.Patch, requests.single().method)
        assertEquals("/api/v1/items/1", requests.single().url.encodedPath)
        assertEquals("""{"name":"b","notes":null}""", sentBody())
    }

    @Test
    fun `a refused write names the fields`() = runTest {
        val body = """{"success":false,"error":"x","violations":[{"path":"name","code":"c","message":"Taken"}]}"""
        val result = api(body, HttpStatusCode.UnprocessableEntity).create(NewItem("a"))

        assertEquals(Result.Error(NetworkError.ValidationError(mapOf("name" to "Taken"))), result)
    }

    @Test
    fun `getAll sends paging sort and filters as query parameters`() = runTest {
        val page = """{"success":true,"data":[],"meta":{"total":0,"page":2,"limit":5,"total_pages":0}}"""
        val filters = mapOf("status[in]" to "todo,done", "name" to "a&b")
        assertIs<Result.Success<*>>(api(page).getAll(2, 5, "name", sortDesc = false, filters = filters))

        val sent = requests.single().url.parameters.entries().associate { it.key to it.value.single() }
        assertEquals(filters + mapOf("page" to "2", "limit" to "5", "sort" to "name:asc"), sent)
    }

    @Test
    fun `getById and delete address the record`() = runTest {
        assertEquals(Result.Success(Item("1", "a")), api(itemBody).getById("1"))
        assertEquals(Result.Success(Unit), api("""{"success":true,"data":null}""").delete("1"))

        assertEquals(listOf(HttpMethod.Get, HttpMethod.Delete), requests.map { it.method })
        assertEquals(setOf("/api/v1/items/1"), requests.map { it.url.encodedPath }.toSet())
    }

    @Test
    fun `batch operations return the count each endpoint reports`() = runTest {
        val ids = listOf("1", "2")
        assertEquals(Result.Success(2), api("""{"success":true,"data":{"soft_deleted":2}}""").bulkDelete(ids))
        assertEquals("""{"ids":["1","2"]}""", sentBody())
        assertEquals(
            Result.Success(2),
            api("""{"success":true,"data":{"items":[],"total":2,"failed":0,"errors":[]}}""").bulkRestore(ids),
        )
        assertEquals(Result.Success(3), api("""{"success":true,"data":{"restored":3}}""").restoreAll())
        assertEquals(
            Result.Success(1),
            api("""{"success":true,"data":{"permanently_deleted":1}}""").bulkPermanentDelete(listOf("1")),
        )
        assertEquals(
            listOf(
                "POST /api/v1/items/delete/bulk",
                "POST /api/v1/items/restore/bulk",
                "POST /api/v1/items/restore/all",
                "DELETE /api/v1/items/trash/bulk",
            ),
            requests.map { "${it.method.value} ${it.url.encodedPath}" },
        )
    }
}
