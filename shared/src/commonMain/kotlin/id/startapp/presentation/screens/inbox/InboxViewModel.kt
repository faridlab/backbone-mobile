package id.startapp.presentation.screens.inbox

import id.startapp.domain.notification.InboxNotification
import id.startapp.domain.notification.NotificationInbox
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.util.kindSentence
import id.startapp.presentation.viewmodel.BaseViewModel
import id.startapp.presentation.viewmodel.UiEffect
import id.startapp.presentation.viewmodel.UiIntent
import id.startapp.presentation.viewmodel.UiState
import id.startapp.presentation.words.Phrase
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val PAGE_SIZE = 20

data class InboxState(
    val items: List<InboxNotification> = emptyList(),
    /** The newest page is being read. */
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    /** The last page read was full, so there may be another. */
    val hasMore: Boolean = false,
    val unreadCount: Long = 0,
    /** Why the last refresh or mark did not work. */
    val failure: Phrase? = null,
    /** Why the last next page did not come. */
    val moreFailure: Phrase? = null,
) : UiState

sealed interface InboxIntent : UiIntent {
    /** Reads the newest page and the unread count. */
    data object Refresh : InboxIntent

    /** Reads the unread count only, for the badge. */
    data object RefreshCount : InboxIntent

    data object LoadMore : InboxIntent

    /** The person opened a notification. */
    data class Open(val id: String) : InboxIntent

    data object MarkAllRead : InboxIntent
}

sealed interface InboxEffect : UiEffect

/**
 * The notification tray. It is kept in memory only. A row shows as read once the server has said
 * so, never before.
 */
class InboxViewModel(
    private val inbox: NotificationInbox,
    private val context: CoroutineContext = Dispatchers.Main.immediate,
) : BaseViewModel<InboxState, InboxIntent, InboxEffect>() {

    private var page = 1
    private var listJob: Job? = null
    private var countJob: Job? = null

    override fun initialState() = InboxState()

    override fun handleIntent(intent: InboxIntent) {
        when (intent) {
            InboxIntent.Refresh -> refresh()
            InboxIntent.RefreshCount -> refreshCount()
            InboxIntent.LoadMore -> loadMore()
            is InboxIntent.Open -> open(intent.id)
            InboxIntent.MarkAllRead -> markAllRead()
        }
    }

    private fun refresh() {
        listJob?.cancel()
        setState { copy(isLoading = true, isLoadingMore = false, failure = null, moreFailure = null) }
        listJob = viewModelScope.launch(context) {
            when (val result = inbox.list(page = 1, limit = PAGE_SIZE)) {
                is Result.Success -> {
                    page = 1
                    setState { copy(items = result.data, isLoading = false, hasMore = result.data.size == PAGE_SIZE) }
                }
                is Result.Error -> setState { copy(isLoading = false, failure = result.error.inListWords()) }
            }
        }
        refreshCount()
    }

    private fun loadMore() {
        if (!currentState.hasMore || listJob?.isActive == true) return
        setState { copy(isLoadingMore = true, moreFailure = null) }
        listJob = viewModelScope.launch(context) {
            when (val result = inbox.list(page = page + 1, limit = PAGE_SIZE)) {
                is Result.Success -> {
                    page++
                    setState {
                        copy(
                            // What arrived meanwhile pushes rows already shown onto the next page.
                            items = (items + result.data).distinctBy { it.id },
                            isLoadingMore = false,
                            hasMore = result.data.size == PAGE_SIZE,
                        )
                    }
                }
                is Result.Error ->
                    setState { copy(isLoadingMore = false, moreFailure = result.error.inListWords()) }
            }
        }
    }

    private fun refreshCount() {
        countJob?.cancel()
        countJob = viewModelScope.launch(context) {
            // Without an answer the badge keeps the last number; the screen reports its own failures.
            val count = (inbox.unreadCount() as? Result.Success)?.data ?: return@launch
            setState { copy(unreadCount = count) }
        }
    }

    private fun open(id: String) {
        if (currentState.items.none { it.id == id && !it.isRead }) return
        mark({ inbox.markRead(id) }) { it.id == id }
    }

    private fun markAllRead() {
        mark({ inbox.markAllRead() }) { true }
    }

    private fun mark(send: suspend () -> Result<Unit>, isMarked: (InboxNotification) -> Boolean) {
        setState { copy(failure = null) }
        viewModelScope.launch(context) {
            when (val result = send()) {
                is Result.Success -> {
                    setState { copy(items = items.map { if (isMarked(it)) it.copy(isRead = true) else it }) }
                    refreshCount()
                }
                is Result.Error -> setState { copy(failure = result.error.kindSentence()) }
            }
        }
    }

    private fun NetworkError.inListWords(): Phrase =
        if (this is NetworkError.NotFound) Phrase("inbox.unavailable") else kindSentence()
}
