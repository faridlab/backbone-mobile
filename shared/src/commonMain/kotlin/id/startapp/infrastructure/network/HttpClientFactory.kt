package id.startapp.infrastructure.network
import kotlin.concurrent.Volatile

import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.events.AppEvent
import id.startapp.infrastructure.events.AppEventBus
import id.startapp.infrastructure.storage.TokenStorage
import kotlin.coroutines.cancellation.CancellationException
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.plugin
import io.ktor.client.statement.request
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/**
 * Factory for creating configured Ktor HTTP clients.
 */
object HttpClientFactory {

    /**
     * Create a new HTTP client with default configuration.
     *
     * @param tokenStorage Optional token storage for authenticated requests
     * @param tokenRefreshProvider Optional provider for transparent 401 token refresh
     * @param engine HTTP engine; the platform's own when null
     * @param log Where debug builds write the HTTP log
     * @return Configured HttpClient
     */
    /** Device identity for multi-device sync headers. Atomically set via [setDeviceIdentity]. */
    @Volatile
    private var deviceIdentity: Pair<String, String?>? = null

    /**
     * Set the device ID and name for X-Device-Id / X-Device-Name headers.
     * Call once during app initialization after Koin resolves KeyValueStorage.
     */
    fun setDeviceIdentity(id: String, name: String? = null) {
        deviceIdentity = id to name
    }

    fun create(
        tokenStorage: TokenStorage? = null,
        tokenRefreshProvider: TokenRefreshProvider? = null,
        appEventBus: AppEventBus? = null,
        engine: HttpClientEngine? = null,
        log: (String) -> Unit = ::println,
    ): HttpClient {
        return createBaseClient(engine, log).also { client ->
            if (tokenStorage != null) {
                installAuthInterceptor(client, tokenStorage, tokenRefreshProvider, appEventBus)
            }
        }
    }

    /**
     * Create an HTTP client for authenticated requests.
     *
     * @param tokenStorage Token storage for injecting auth headers
     * @param tokenRefreshProvider Optional provider for transparent 401 token refresh
     * @return Configured HttpClient with auth interceptor
     */
    fun createAuthenticated(
        tokenStorage: TokenStorage,
        tokenRefreshProvider: TokenRefreshProvider? = null,
        appEventBus: AppEventBus? = null,
    ): HttpClient {
        return createBaseClient().also { client ->
            installAuthInterceptor(client, tokenStorage, tokenRefreshProvider, appEventBus)
        }
    }

    /**
     * Create a base HttpClient with common plugins (JSON, timeouts, logging).
     */
    private fun createBaseClient(
        engine: HttpClientEngine? = null,
        log: (String) -> Unit = ::println,
    ): HttpClient {
        val config: HttpClientConfig<*>.() -> Unit = {
            installJsonSerialization()
            installTimeouts()
            installLogging(log)
            installResponseValidation()
        }
        return if (engine != null) HttpClient(engine, config) else HttpClient(config)
    }

    /**
     * Install JSON serialization configuration.
     */
    private fun io.ktor.client.HttpClientConfig<*>.installJsonSerialization() {
        install(ContentNegotiation) {
            json(
                Json {
                    ignoreUnknownKeys = true
                    explicitNulls = false
                    prettyPrint = false
                    isLenient = true
                }
            )
        }
    }

    /**
     * Install timeout configuration.
     *
     * Default values: Request: 30s, Connect: 10s, Socket: 30s
     */
    private fun io.ktor.client.HttpClientConfig<*>.installTimeouts() {
        install(HttpTimeout) {
            requestTimeoutMillis = BuildConfig.REQUEST_TIMEOUT_MS
            connectTimeoutMillis = BuildConfig.CONNECT_TIMEOUT_MS
            socketTimeoutMillis = BuildConfig.SOCKET_TIMEOUT_MS
        }
    }

    /**
     * Install logging based on build type.
     *
     * Debug builds: Full logging (ALL), without the access token and without auth requests
     * Release builds: No logging (NONE) for security
     */
    private fun io.ktor.client.HttpClientConfig<*>.installLogging(log: (String) -> Unit) {
        install(Logging) {
            level = if (BuildConfig.IS_DEBUG) {
                LogLevel.ALL
            } else {
                LogLevel.NONE
            }
            // Device logs are readable by others (bug reports, shared consoles), so no credential may
            // reach them. Auth requests are left out whole: their bodies are passwords and tokens. So
            // are notification requests, whose answers are personal text, and two-factor requests,
            // whose bodies are the setup secret and codes, wherever a service mounts them.
            sanitizeHeader { header -> header == HttpHeaders.Authorization }
            filter { request ->
                val url = request.url.buildString()
                !ApiConfig.Auth.isAuthUrl(url) && "/notifications/" !in url && "mfa" !in request.url.pathSegments
            }
            // Custom logger that keeps the request line, headers, and JSON bodies
            // but replaces binary/multipart bodies (e.g. file/image uploads) with a
            // placeholder — so uploads still appear in the log (you can see the
            // endpoint + response) without dumping tens of KB of raw bytes.
            logger = object : Logger {
                override fun log(message: String) = log(stripBinaryBody(message))
            }
        }
    }

    /** Matches a Ktor log line announcing a binary/multipart body content type. */
    private val binaryBodyContentType = Regex(
        "BODY Content-Type: (multipart|image|application/octet-stream)",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Replace the `BODY START … BODY END` section of a Ktor log message with a
     * placeholder when the body is binary/multipart, leaving the request line,
     * headers, and any JSON body intact. No-op for non-binary messages.
     */
    private fun stripBinaryBody(message: String): String {
        if (!binaryBodyContentType.containsMatchIn(message)) return message
        val startMarker = message.indexOf("BODY START")
        if (startMarker < 0) return message
        val newlineAfterStart = message.indexOf('\n', startMarker)
        if (newlineAfterStart < 0) return message
        val bodyStart = newlineAfterStart + 1
        val bodyEnd = message.indexOf("BODY END", bodyStart)
        if (bodyEnd < 0) return message
        return message.substring(0, bodyStart) +
            "…[binary body omitted]\n" +
            message.substring(bodyEnd)
    }

    /**
     * Install response validation to convert non-2xx HTTP responses to NetworkError
     * before Ktor's content negotiation attempts to deserialize the body.
     */
    private fun io.ktor.client.HttpClientConfig<*>.installResponseValidation() {
        HttpResponseValidator {
            validateResponse { response ->
                val refusesRefreshToken = response.request.url.toString() == ApiConfig.Auth.REFRESH &&
                    response.status in setOf(HttpStatusCode.BadRequest, HttpStatusCode.Unauthorized)
                if (refusesRefreshToken) {
                    // The backend answers 400 to a dead refresh token. Read as a plain validation
                    // error it would look like any other bad request, not like the end of the session.
                    throw NetworkError.Unauthorized()
                }
                if (!response.status.isSuccess()) {
                    throw handleApiError(response)
                }
            }
        }
    }

    /**
     * Install auth interceptor on an existing HttpClient.
     *
     * Uses HttpSend plugin to:
     * 1. Read the Bearer token from TokenStorage before EVERY request
     * 2. On 401: attempt token refresh (if provider available), then retry once
     * 3. Announce the end of the session once the refresh endpoint refused it
     *
     * Requests that need no session (login, register, …) pass through without a token.
     */
    private fun installAuthInterceptor(
        client: HttpClient,
        tokenStorage: TokenStorage,
        tokenRefreshProvider: TokenRefreshProvider?,
        appEventBus: AppEventBus? = null,
    ) {
        client.plugin(HttpSend).intercept { request ->
            val isPublic = ApiConfig.Auth.isPublic(request.url.buildString())
            val token = if (isPublic) null else tokenStorage.getAccessToken()
            if (token != null && !request.headers.contains(HttpHeaders.Authorization)) {
                request.headers.append(HttpHeaders.Authorization, "Bearer $token")
            }

            // Attach device identity headers for multi-device sync
            deviceIdentity?.let { (id, name) ->
                if (!request.headers.contains("X-Device-Id")) {
                    request.headers.append("X-Device-Id", id)
                }
                if (name != null && !request.headers.contains("X-Device-Name")) {
                    request.headers.append("X-Device-Name", name)
                }
            }

            val call = execute(request)

            if (isPublic || call.response.status.value != 401) return@intercept call

            // 401 — attempt refresh if provider available
            if (tokenRefreshProvider != null) {
                when (tokenRefreshProvider.refreshToken(failedAccessToken = token)) {
                    is Result.Success -> {
                        // Retry with new token
                        request.headers.remove(HttpHeaders.Authorization)
                        tokenStorage.getAccessToken()?.let { newToken ->
                            request.headers.append(HttpHeaders.Authorization, "Bearer $newToken")
                        }
                        return@intercept execute(request)
                    }
                    is Result.Error -> {
                        // The provider removes the token only when the session is really over; after
                        // a refresh that merely failed, the next request simply tries again.
                        if (token != null && tokenStorage.getAccessToken() == null) {
                            appEventBus?.tryEmit(AppEvent.SessionExpired)
                        }
                    }
                }
            } else {
                try { tokenStorage.clearToken() } catch (e: Exception) { if (e is CancellationException) throw e }
                appEventBus?.tryEmit(AppEvent.SessionExpired)
            }

            call
        }
    }
}
