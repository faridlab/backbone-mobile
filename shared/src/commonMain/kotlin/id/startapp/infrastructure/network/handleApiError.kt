package id.startapp.infrastructure.network

import id.startapp.domain.types.NetworkError
import id.startapp.infrastructure.monitoring.CrashReporter
import io.ktor.client.call.body
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.Clock
import kotlinx.io.IOException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * The body of a refused request.
 *
 * Resource endpoints answer `{"success":false,"error":"...","violations":[...]}`. Auth endpoints
 * answer a flat `{"error":"..."}` or `{"message":"..."}`, and the rate limiter adds `reset_at`.
 */
@Serializable
data class ApiErrorBody(
    val error: String? = null,
    val message: String? = null,
    /** Machine-readable reason of a refusal, where the service sends one. */
    val code: String? = null,
    val violations: List<ApiViolation> = emptyList(),
    /** Unix time in seconds at which a rate-limited caller may try again. */
    @SerialName("reset_at")
    val resetAt: Long? = null,
) {
    /**
     * The text for a person. `message` wins because a body that carries both uses `error` for a
     * machine-readable code.
     */
    val sentence: String?
        get() = message ?: error
}

/**
 * One broken rule. [path] names the field as the API spells it (`dueDate`, `lines/3/amount`) and
 * is empty when the rule concerns the whole record.
 */
@Serializable
data class ApiViolation(
    val path: String = "",
    val code: String = "",
    val params: JsonObject = JsonObject(emptyMap()),
    val message: String = "",
)

/** Key under which [NetworkError.ValidationError] carries a message that belongs to no field. */
private const val GENERAL_ERROR_KEY = "general"

/** Wait suggested when a 429 does not say how long to wait. */
private const val MIN_RETRY_AFTER_SECONDS = 1L

private val errorJson = Json {
    ignoreUnknownKeys = true
    // Read an explicit null as "absent" for the fields that have a default.
    coerceInputValues = true
}

/**
 * Convert HTTP response errors to NetworkError.
 *
 * @param response The HTTP response
 * @return NetworkError instance
 */
suspend fun handleApiError(response: HttpResponse): NetworkError {
    return when (response.status) {
        HttpStatusCode.Unauthorized -> NetworkError.Unauthorized(
            errorBody = response.bodyOrNull()
        )
        HttpStatusCode.Forbidden -> NetworkError.Forbidden(
            errorBody = response.bodyOrNull()
        )
        HttpStatusCode.NotFound -> NetworkError.NotFound(
            resource = response.call.request.url.encodedPath
        )
        HttpStatusCode.Conflict -> NetworkError.ConflictError(
            errorBody = response.bodyOrNull()
        )
        HttpStatusCode.BadRequest,
        HttpStatusCode.UnprocessableEntity -> {
            val errorBody = response.bodyOrNull()
            NetworkError.ValidationError(
                errors = parseValidationErrors(errorBody)
            )
        }
        HttpStatusCode.TooManyRequests -> tooManyRequests(response)
        else -> when (val status = response.status.value) {
            in 500..599 -> NetworkError.ServerError(
                statusCode = status,
                errorBody = response.bodyOrNull()
            )
            else -> NetworkError.UnknownError()
        }
    }
}

/**
 * Get response body as text if available.
 */
private suspend inline fun HttpResponse.bodyOrNull(): String? {
    return try {
        body<String>()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}

/**
 * Decode an error body, or return null when it is not one of the JSON shapes in [ApiErrorBody]
 * (a proxy's HTML page, plain text from a request refused before it reached a handler).
 */
fun parseApiErrorBody(body: String?): ApiErrorBody? {
    if (body.isNullOrBlank()) return null
    return try {
        errorJson.decodeFromString<ApiErrorBody>(body)
    } catch (_: SerializationException) {
        null
    }
}

/**
 * Field messages keyed by the violation's path. Messages that name no field go under
 * [GENERAL_ERROR_KEY], as does the sentence of a body without violations.
 */
private fun parseValidationErrors(errorBody: String?): Map<String, String> {
    if (errorBody.isNullOrBlank()) return emptyMap()
    val parsed = parseApiErrorBody(errorBody)
    if (parsed == null || parsed.violations.isEmpty()) {
        return mapOf(GENERAL_ERROR_KEY to (parsed?.sentence ?: errorBody))
    }
    return parsed.violations
        .groupBy { it.path.ifEmpty { GENERAL_ERROR_KEY } }
        .mapValues { (_, broken) -> broken.joinToString("; ") { it.message.ifEmpty { it.code } } }
}

private suspend fun tooManyRequests(response: HttpResponse): NetworkError.TooManyRequests {
    val body = parseApiErrorBody(response.bodyOrNull())
    val retryAfter = response.headers[HttpHeaders.RetryAfter]?.toLongOrNull()
        ?: body?.resetAt?.minus(Clock.System.now().epochSeconds)
        ?: MIN_RETRY_AFTER_SECONDS
    val seconds = retryAfter.coerceIn(MIN_RETRY_AFTER_SECONDS, Int.MAX_VALUE.toLong()).toInt()
    val sentence = body?.sentence ?: return NetworkError.TooManyRequests(seconds)
    return NetworkError.TooManyRequests(seconds, sentence)
}

/**
 * Wrap a suspending API call in a Result type.
 *
 * @param block The API call to execute
 * @return Result with data or NetworkError
 */
suspend inline fun <T> apiCall(
    crossinline block: suspend () -> T
): id.startapp.domain.types.Result<T> = try {
    val data = block()
    id.startapp.domain.types.Result.Success(data)
} catch (e: CancellationException) {
    // Leaving a screen cancels its requests. That is not a failure: swallowing it would keep the
    // cancelled coroutine running and fill the crash reports with normal navigation.
    throw e
} catch (e: IOException) {
    CrashReporter.addBreadcrumb("network", "Connectivity error", mapOf("error" to (e.message ?: "unknown")))
    id.startapp.domain.types.Result.Error(NetworkError.ConnectivityError(e))
} catch (e: kotlinx.serialization.SerializationException) {
    CrashReporter.captureException(e)
    id.startapp.domain.types.Result.Error(
        NetworkError.ValidationError(mapOf("general" to "Response parsing error: ${e.message}"))
    )
} catch (e: NetworkError) {
    id.startapp.domain.types.Result.Error(e)
} catch (e: Exception) {
    CrashReporter.captureException(e)
    id.startapp.domain.types.Result.Error(NetworkError.UnknownError(e))
}
