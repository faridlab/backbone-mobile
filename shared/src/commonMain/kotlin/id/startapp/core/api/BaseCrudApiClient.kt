package id.startapp.core.api

import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.RetryConfig
import id.startapp.infrastructure.network.apiCall
import id.startapp.infrastructure.network.calculateBackoff
import id.startapp.infrastructure.network.isRetryable
import id.startapp.infrastructure.pagination.BackendPaginatedResponse
import id.startapp.infrastructure.pagination.BackendSingleResponse
import id.startapp.infrastructure.pagination.PaginatedApiResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import kotlinx.coroutines.delay
import kotlinx.datetime.Clock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Encodes write bodies. A field equal to its Kotlin default is still sent, because the server's
 * default may differ. A null is left out: the server reads an absent optional field as empty,
 * and may refuse a body that names a field the caller has no right to set.
 */
@PublishedApi
internal val requestBodyJson = Json {
    encodeDefaults = true
    explicitNulls = false
}

@Serializable
private data class BatchIdsRequest(val ids: List<String>)

/** Counts returned by the batch endpoints. Each endpoint fills only its own field. */
@Serializable
private data class BatchCounts(
    @SerialName("soft_deleted")
    val softDeleted: Int = 0,
    @SerialName("permanently_deleted")
    val permanentlyDeleted: Int = 0,
    val restored: Int = 0,
    val total: Int = 0,
)

// Generic CRUD base for generated API clients.
//
// Ktor's body() is reified, so it cannot be called with an erased generic type E
// inside this abstract class. Subclasses implement the two abstract deserialize hooks,
// calling body() with the concrete entity type at the subclass level.
//
// Generated subclass example:
//   class OrderApiClient(httpClient: HttpClient, baseUrl: String)
//       : BaseCrudApiClient<Order>(httpClient, baseUrl) {
//       override val basePath = "$baseUrl/api/v1/backbone/orders"
//       override suspend fun deserializeOne(r: HttpResponse): Order = r.body()
//       override suspend fun deserializeList(r: HttpResponse): BackendPaginatedResponse<Order> = r.body()
//   }
//
// One function per backend endpoint, and generated repositories call them as members.
@Suppress("TooManyFunctions")
abstract class BaseCrudApiClient<E>(
    protected val httpClient: HttpClient,
    protected val baseUrl: String,
) {
    protected abstract val basePath: String

    // Implemented by generated subclass with concrete reified body() call
    protected abstract suspend fun deserializeOne(response: HttpResponse): E
    protected abstract suspend fun deserializeList(response: HttpResponse): BackendPaginatedResponse<E>

    // Expose for extension functions — mirrors AgentTaskApiClient pattern
    internal val client: HttpClient get() = httpClient
    internal val serverUrl: String get() = baseUrl

    // ── 6A — Retry configuration ──────────────────────────────────────────────
    //
    // Override in a generated subclass or custom extension to use a different
    // retry policy (e.g. RetryConfig.noRetry() for mutation-heavy clients).
    protected open val retryConfig: RetryConfig = RetryConfig.default()

    // ── 6B — Request timeout ──────────────────────────────────────────────────
    //
    // Applied per-request via Ktor's timeout {} block.
    // Override to increase for long-running endpoints (e.g. file uploads).
    protected open val requestTimeoutMs: Long = 30_000L

    // ── 8B — Correlation ID ───────────────────────────────────────────────────
    //
    // Generates a unique ID per request that is sent as X-Correlation-ID.
    // Backend logs and Sentry traces can be joined on this value for end-to-end
    // visibility across the mobile→API boundary.
    // Override to use a full UUID library if available in your project.
    protected open fun newCorrelationId(): String =
        "mob-${Clock.System.now().toEpochMilliseconds()}-${(10000..99999).random()}"

    // ── 6A: internal retry wrapper around apiCall ─────────────────────────────

    protected suspend fun <T> retryApiCall(block: suspend () -> Result<T>): Result<T> {
        for (attempt in 0 until retryConfig.maxAttempts) {
            val result = block()
            if (result is Result.Success) return result
            val error = (result as Result.Error).error
            val isLastAttempt = attempt >= retryConfig.maxAttempts - 1
            if (!isLastAttempt && error.isRetryable()) {
                delay(calculateBackoff(attempt + 1, retryConfig))
            } else {
                return result
            }
        }
        // Unreachable when maxAttempts >= 1, satisfies Kotlin exhaustive return
        return block()
    }

    // ── CRUD methods ──────────────────────────────────────────────────────────

    suspend fun getById(id: String): Result<E> =
        call({ send(HttpMethod.Get, "/$id", correlationId = it) }) { deserializeOne(it) }

    /**
     * One page of records.
     *
     * [filters] are sent as query parameters in the backend's filter syntax: `status` to `done`
     * for equality, or an operator in brackets such as `total[gte]` to `100`,
     * `status[in]` to `todo,done` and `name[contain]` to `ann`.
     */
    suspend fun getAll(
        page: Int = 1,
        limit: Int = 20,
        sortBy: String = "created_at",
        sortDesc: Boolean = true,
        filters: Map<String, String> = emptyMap(),
    ): Result<PaginatedApiResponse<E>> {
        val query = mapOf(
            "page" to page.toString(),
            "limit" to limit.toString(),
            "sort" to if (sortDesc) "$sortBy:desc" else "$sortBy:asc",
        )
        return call({ send(HttpMethod.Get, query = filters + query, correlationId = it) }) {
            deserializeList(it).toPaginatedApiResponse()
        }
    }

    /**
     * Create a record from the entity or from a request type holding only the writable fields.
     *
     * Sent once, never retried: after a timeout the record may already exist, and a second POST
     * would create it twice.
     *
     * [idempotencyKey], here and on the other writes, is the key the sync engine gives a queued
     * change. The server answers a repeat with the first result instead of applying it again.
     */
    suspend inline fun <reified I> create(input: I, idempotencyKey: String? = null): Result<E> =
        write(HttpMethod.Post, retry = false, idempotencyKey = idempotencyKey) { requestBodyJson.encodeToString(input) }

    /** Replace the record. An optional field that is null in [input] is cleared. */
    suspend inline fun <reified I> update(id: String, input: I, idempotencyKey: String? = null): Result<E> =
        write(HttpMethod.Put, "/$id", idempotencyKey = idempotencyKey) { requestBodyJson.encodeToString(input) }

    /** Change only the named [fields]. A `JsonNull` clears its field; an absent key keeps it. */
    suspend fun patch(id: String, fields: JsonObject, idempotencyKey: String? = null): Result<E> =
        write(HttpMethod.Patch, "/$id", idempotencyKey = idempotencyKey) { fields.toString() }

    suspend fun delete(id: String, idempotencyKey: String? = null): Result<Unit> =
        call({ send(HttpMethod.Delete, "/$id", idempotencyKey = idempotencyKey, correlationId = it) }) { }

    // ── Batch operations: all or nothing on the server, answering the affected count ──────────

    /** Soft-delete many records by id. */
    suspend fun bulkDelete(ids: List<String>): Result<Int> =
        batch(HttpMethod.Post, "/delete/bulk", ids) { it.softDeleted }

    /** Restore many soft-deleted records by id. */
    suspend fun bulkRestore(ids: List<String>): Result<Int> =
        batch(HttpMethod.Post, "/restore/bulk", ids) { it.total }

    /** Restore every soft-deleted record. */
    suspend fun restoreAll(): Result<Int> =
        batch(HttpMethod.Post, "/restore/all", ids = null) { it.restored }

    /** Permanently delete many soft-deleted records by id. */
    suspend fun bulkPermanentDelete(ids: List<String>): Result<Int> =
        batch(HttpMethod.Delete, "/trash/bulk", ids) { it.permanentlyDeleted }

    // ── Transport ─────────────────────────────────────────────────────────────

    // [encode] runs inside apiCall so that an input that cannot be encoded is a Result.Error too.
    @PublishedApi
    internal suspend fun write(
        method: HttpMethod,
        path: String = "",
        retry: Boolean = true,
        idempotencyKey: String? = null,
        encode: () -> String,
    ): Result<E> =
        call({ send(method, path, body = encode(), idempotencyKey = idempotencyKey, correlationId = it) }, retry) { deserializeOne(it) }

    private suspend fun batch(
        method: HttpMethod,
        path: String,
        ids: List<String>?,
        count: (BatchCounts) -> Int,
    ): Result<Int> {
        val body = ids?.let { requestBodyJson.encodeToString(BatchIdsRequest(it)) }
        return call({ send(method, path, body = body, correlationId = it) }) {
            count(it.body<BackendSingleResponse<BatchCounts>>().data)
        }
    }

    private suspend fun <T> call(
        request: suspend (correlationId: String) -> HttpResponse,
        retry: Boolean = true,
        read: suspend (HttpResponse) -> T,
    ): Result<T> {
        // One id for all attempts, so the backend logs show them as the same operation.
        val correlationId = newCorrelationId()
        val attempt: suspend () -> Result<T> = { apiCall { read(request(correlationId)) } }
        return if (retry) retryApiCall(attempt) else attempt()
    }

    private suspend fun send(
        method: HttpMethod,
        path: String = "",
        query: Map<String, String> = emptyMap(),
        body: String? = null,
        idempotencyKey: String? = null,
        correlationId: String,
    ): HttpResponse = httpClient.request("$basePath$path") {
        this.method = method
        header("X-Correlation-ID", correlationId)
        idempotencyKey?.let { header("Idempotency-Key", it) }
        timeout { requestTimeoutMillis = requestTimeoutMs }
        query.forEach { (key, value) -> parameter(key, value) }
        body?.let { setBody(TextContent(it, ContentType.Application.Json)) }
    }
}
