package id.startapp.presentation.screens.account

import id.startapp.infrastructure.database.dao.ConflictDao
import id.startapp.infrastructure.database.dao.SyncHistoryDao
import id.startapp.infrastructure.events.AppEvent
import id.startapp.infrastructure.sync.OutboxManager
import id.startapp.infrastructure.sync.SyncState
import id.startapp.presentation.viewmodel.BaseViewModel
import id.startapp.presentation.viewmodel.UiEffect
import id.startapp.presentation.viewmodel.UiIntent
import id.startapp.presentation.viewmodel.UiState
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

data class SyncStatus(
    /** Changes made here that the server does not have yet, the failed ones not included. */
    val waiting: Long = 0,
    /** Changes that are not sent again until the person asks for it. */
    val failed: Long = 0,
    /** Changes the server did not take because the record had changed there too. */
    val conflicts: Long = 0,
    /** When a sync last finished without errors, in epoch milliseconds; null when not known. */
    val lastSuccessAt: Long? = null,
    val isSyncing: Boolean = false,
) : UiState

sealed interface SyncIntent : UiIntent {
    data object Refresh : SyncIntent
    data object SyncNow : SyncIntent
    data object RetryFailed : SyncIntent
}

sealed interface SyncEffect : UiEffect

/**
 * What the device still has to send, read from the database again whenever it may have changed.
 *
 * @param requestSync asks the platform for a sync; it runs later, or not while offline
 */
class SyncViewModel(
    private val outbox: OutboxManager,
    private val conflicts: ConflictDao,
    private val history: SyncHistoryDao,
    syncState: Flow<SyncState>,
    events: Flow<AppEvent>,
    private val requestSync: () -> Unit,
    context: CoroutineContext = Dispatchers.Main.immediate,
) : BaseViewModel<SyncStatus, SyncIntent, SyncEffect>() {

    init {
        viewModelScope.launch(context) {
            syncState.map { it.isSyncing to it.pendingCount }.collect { (syncing, _) ->
                setState { copy(isSyncing = syncing) }
                refresh()
            }
        }
        viewModelScope.launch(context) {
            // A finished cycle writes its history after the state above last changed, and a
            // change that fails leaves the number of unsent ones as it was.
            merge(
                events.filterIsInstance<AppEvent.SyncCompleted>(),
                events.filterIsInstance<AppEvent.OutboxUpdated>(),
            ).collect { refresh() }
        }
    }

    override fun initialState() = SyncStatus()

    override fun handleIntent(intent: SyncIntent) {
        when (intent) {
            SyncIntent.Refresh -> refresh()
            SyncIntent.SyncNow -> requestSync()
            SyncIntent.RetryFailed -> {
                outbox.retryAllFailed()
                refresh()
                requestSync()
            }
        }
    }

    private fun refresh() {
        val failed = outbox.countByStatus("failed")
        val unsent = outbox.countUnsent()
        val inConflict = conflicts.countUnresolved()
        val lastSuccess = history.getLastCompletedAt()
        setState {
            copy(waiting = unsent - failed, failed = failed, conflicts = inConflict, lastSuccessAt = lastSuccess)
        }
    }
}
