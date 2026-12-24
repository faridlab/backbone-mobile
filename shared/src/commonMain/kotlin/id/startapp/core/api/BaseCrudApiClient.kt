package id.startapp.core.api

import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.RetryConfig
import id.startapp.infrastructure.network.apiCall
import id.startapp.infrastructure.network.calculateBackoff
import id.startapp.infrastructure.network.isRetryable
import id.startapp.infrastructure.pagination.BackendPaginatedResponse
import id.startapp.infrastructure.pagination.PaginatedApiResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import kotlinx.coroutines.delay
import kotlinx.datetime.Clock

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

    suspend fun getById(id: String): Result<E> {
        val correlationId = newCorrelationId()
        return retryApiCall {
            apiCall {
                deserializeOne(
                    httpClient.get("$basePath/$id") {
                        header("X-Correlation-ID", correlationId)
                        timeout { requestTimeoutMillis = requestTimeoutMs }
                    }
                )
            }
        }
    }

    suspend fun getAll(
        page: Int = 1,
        limit: Int = 20,
        sortBy: String = "created_at",
        sortDesc: Boolean = true,
    ): Result<PaginatedApiResponse<E>> {
        val correlationId = newCorrelationId()
        val sortParam = if (sortDesc) "$sortBy:desc" else "$sortBy:asc"
        return retryApiCall {
            apiCall {
                val response = deserializeList(
                    httpClient.get(basePath) {
                        header("X-Correlation-ID", correlationId)
                        timeout { requestTimeoutMillis = requestTimeoutMs }
                        parameter("page", page)
                        parameter("limit", limit)
                        parameter("sort", sortParam)
                    }
                )
                response.toPaginatedApiResponse()
            }
        }
    }

    suspend fun delete(id: String): Result<Unit> {
        val correlationId = newCorrelationId()
        return retryApiCall {
            apiCall {
                httpClient.delete("$basePath/$id") {
                    header("X-Correlation-ID", correlationId)
                    timeout { requestTimeoutMillis = requestTimeoutMs }
                }.body()
            }
        }
    }
}
