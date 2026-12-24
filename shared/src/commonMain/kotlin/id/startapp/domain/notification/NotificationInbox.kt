package id.startapp.domain.notification

import id.startapp.domain.types.Result

/**
 * One notification in the signed-in person's tray. Its text is personal: it is neither logged nor
 * stored on the device.
 *
 * @property createdAt an ISO-8601 time, when the server says
 */
data class InboxNotification(
    val id: String,
    val title: String,
    val message: String,
    val isRead: Boolean,
    val createdAt: String?,
)

/** The signed-in person's in-app notifications. The server decides whose from the session. */
interface NotificationInbox {

    /** The page numbered [page], from 1, of [limit] rows at most, newest first. */
    suspend fun list(page: Int, limit: Int): Result<List<InboxNotification>>

    suspend fun unreadCount(): Result<Long>

    suspend fun markRead(id: String): Result<Unit>

    suspend fun markAllRead(): Result<Unit>
}
