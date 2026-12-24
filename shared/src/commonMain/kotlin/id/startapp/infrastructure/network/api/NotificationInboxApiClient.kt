package id.startapp.infrastructure.network.api

import id.startapp.domain.notification.InboxNotification
import id.startapp.domain.notification.NotificationInbox
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.ApiConfig
import id.startapp.infrastructure.network.apiCall
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import io.ktor.http.encodeURLPathPart
import io.ktor.serialization.ContentConvertException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * The inbox routes of the backend's identity module.
 *
 * @property baseUrl where the service mounts them; a product whose service mounts them elsewhere
 * replaces the Koin definition
 */
class NotificationInboxApiClient(
    private val httpClient: HttpClient,
    private val baseUrl: String = ApiConfig.baseUrl,
) : NotificationInbox {

    override suspend fun list(page: Int, limit: Int): Result<List<InboxNotification>> = apiCall {
        httpClient.get("$baseUrl/notifications/me") {
            parameter("page", page)
            parameter("limit", limit)
        }.read<NotificationListResponse>().data.map { it.toNotification() }
    }

    override suspend fun unreadCount(): Result<Long> = apiCall {
        httpClient.get("$baseUrl/notifications/me/unread-count").read<UnreadCountResponse>().data.count
    }

    override suspend fun markRead(id: String): Result<Unit> = apiCall {
        httpClient.post("$baseUrl/notifications/${id.encodeURLPathPart()}/read")
        Unit
    }

    override suspend fun markAllRead(): Result<Unit> = apiCall {
        httpClient.post("$baseUrl/notifications/me/read-all")
        Unit
    }

    // A parse error quotes the answer it failed on, and the error is sent on to crash reports.
    private suspend inline fun <reified T> HttpResponse.read(): T = try {
        body<T>()
    } catch (_: ContentConvertException) {
        throw NetworkError.UnknownError()
    } catch (_: SerializationException) {
        throw NetworkError.UnknownError()
    }
}

@Serializable
private data class NotificationListResponse(val data: List<NotificationDto>)

@Serializable
private data class NotificationDto(
    val id: String,
    val title: String = "",
    val message: String = "",
    val isRead: Boolean = false,
    val createdAt: String? = null,
) {
    fun toNotification() = InboxNotification(id, title, message, isRead, createdAt)
}

@Serializable
private data class UnreadCountResponse(val data: UnreadCountDto)

@Serializable
private data class UnreadCountDto(val count: Long)
