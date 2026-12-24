package id.startapp.presentation.screens.inbox

import id.startapp.domain.types.NetworkError
import id.startapp.presentation.words.Phrase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers

private val OFFLINE = NetworkError.ConnectivityError()

class InboxViewModelTest {

    private val server = FakeNotificationInbox(notifications(3))
    private val viewModel = InboxViewModel(server, Dispatchers.Unconfined)
    private val state get() = viewModel.currentState

    private fun send(intent: InboxIntent) = viewModel.onIntent(intent)

    @Test
    fun `refreshing shows the newest page and the unread count`() {
        send(InboxIntent.Refresh)

        assertEquals(listOf("n1", "n2", "n3"), state.items.map { it.id })
        assertEquals(3L, state.unreadCount)
        assertFalse(state.hasMore)
        assertFalse(state.isLoading)
    }

    @Test
    fun `the badge alone is refreshed without reading the list`() {
        send(InboxIntent.RefreshCount)

        assertEquals(3L, state.unreadCount)
        assertEquals(listOf("count"), server.calls)
    }

    @Test
    fun `a full page offers more and the next one is added without repeats`() {
        server.rows = notifications(25)
        send(InboxIntent.Refresh)
        assertEquals(20, state.items.size)
        assertTrue(state.hasMore)

        // Something arrived, which moves a row already shown onto the next page.
        server.rows = notifications(1).map { it.copy(id = "new") } + server.rows
        send(InboxIntent.LoadMore)

        assertEquals((1..25).map { "n$it" }, state.items.map { it.id })
        assertFalse(state.hasMore)
    }

    @Test
    fun `a next page that fails keeps the rows and can be asked for again`() {
        server.rows = notifications(25)
        send(InboxIntent.Refresh)
        server.refusal = OFFLINE

        send(InboxIntent.LoadMore)
        assertEquals(20, state.items.size)
        assertEquals(Phrase("error.connectivity"), state.moreFailure)
        assertTrue(state.hasMore)

        server.refusal = null
        send(InboxIntent.LoadMore)
        assertEquals(25, state.items.size)
        assertNull(state.moreFailure)
    }

    @Test
    fun `opening an unread notification marks it read and lowers the badge`() {
        send(InboxIntent.Refresh)

        send(InboxIntent.Open("n2"))

        assertEquals(listOf(false, true, false), state.items.map { it.isRead })
        assertEquals(2L, state.unreadCount)
    }

    @Test
    fun `opening a read notification asks for nothing`() {
        server.rows = notifications(1).map { it.copy(isRead = true) }
        send(InboxIntent.Refresh)
        server.calls.clear()

        send(InboxIntent.Open("n1"))

        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `a refused mark leaves the row unread and says why`() {
        send(InboxIntent.Refresh)
        server.refusal = NetworkError.ServerError(500, "database says no")

        send(InboxIntent.Open("n2"))

        assertFalse(state.items[1].isRead)
        assertEquals(3L, state.unreadCount)
        assertEquals(Phrase("error.server", mapOf("status" to 500)), state.failure)
    }

    @Test
    fun `marking all read clears the rows and the badge`() {
        send(InboxIntent.Refresh)

        send(InboxIntent.MarkAllRead)

        assertTrue(state.items.all { it.isRead })
        assertEquals(0L, state.unreadCount)
    }

    @Test
    fun `a refused mark all changes nothing`() {
        send(InboxIntent.Refresh)
        server.refusal = OFFLINE

        send(InboxIntent.MarkAllRead)

        assertTrue(state.items.none { it.isRead })
        assertEquals(3L, state.unreadCount)
        assertEquals(Phrase("error.connectivity"), state.failure)
    }

    @Test
    fun `a failed refresh keeps what was shown and a good one clears the failure`() {
        send(InboxIntent.Refresh)
        server.refusal = OFFLINE

        send(InboxIntent.Refresh)
        assertEquals(3, state.items.size)
        assertEquals(3L, state.unreadCount)
        assertEquals(Phrase("error.connectivity"), state.failure)

        server.refusal = null
        send(InboxIntent.Refresh)
        assertNull(state.failure)
    }

    @Test
    fun `a service without an inbox is said to have none`() {
        server.refusal = NetworkError.NotFound("/notifications/me")

        send(InboxIntent.Refresh)

        assertEquals(Phrase("inbox.unavailable"), state.failure)
    }
}
