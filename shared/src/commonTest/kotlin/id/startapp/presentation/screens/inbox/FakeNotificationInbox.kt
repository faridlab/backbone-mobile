package id.startapp.presentation.screens.inbox

import id.startapp.domain.notification.InboxNotification
import id.startapp.domain.notification.NotificationInbox
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result

/** A server with [rows] in the tray, newest first. */
class FakeNotificationInbox(var rows: List<InboxNotification> = emptyList()) : NotificationInbox {

    /** While set, every call is refused with it. */
    var refusal: NetworkError? = null
    val calls = mutableListOf<String>()

    private fun <T> answer(call: String, value: () -> T): Result<T> {
        calls += call
        return refusal?.let { Result.Error(it) } ?: Result.Success(value())
    }

    override suspend fun list(page: Int, limit: Int) =
        answer("list $page") { rows.drop((page - 1) * limit).take(limit) }

    override suspend fun unreadCount() = answer("count") { rows.count { !it.isRead }.toLong() }

    override suspend fun markRead(id: String) = answer("read $id") {
        rows = rows.map { if (it.id == id) it.copy(isRead = true) else it }
    }

    override suspend fun markAllRead() = answer("read all") {
        rows = rows.map { it.copy(isRead = true) }
    }
}

fun notifications(count: Int) =
    (1..count).map { InboxNotification("n$it", "Title $it", "Message $it", isRead = false, createdAt = null) }
