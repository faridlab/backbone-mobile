package id.startapp.presentation.screens.account

import id.startapp.infrastructure.events.AppEvent
import id.startapp.infrastructure.sync.SyncTestBed
import id.startapp.infrastructure.sync.syncViewModel
import kotlinx.coroutines.Dispatchers
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SyncViewModelTest {

    private val bed = SyncTestBed()
    private var syncRequests = 0

    private fun viewModel() = bed.syncViewModel { syncRequests++ }

    @AfterTest
    fun tearDown() = bed.close()

    private fun completeSync(id: String, status: String) {
        bed.history.startSync(id, "manual")
        bed.history.completeSync(id, 0, 0, 0, 0, null, status)
    }

    @Test
    fun `waiting and failed and conflicting changes are counted apart`() {
        bed.queue("waiting")
        bed.queue("sending")
        bed.outboxDao.markSyncing("sending")
        bed.queue("failed")
        bed.outboxDao.updateStatus("failed", "failed", "secret server answer")
        bed.conflictDao.addConflict("c1", SyncTestBed.ENTITY_TYPE, "1", "{}", "{}", 1, 2)

        val state = viewModel().currentState

        assertEquals(2, state.waiting)
        assertEquals(1, state.failed)
        assertEquals(1, state.conflicts)
    }

    @Test
    fun `the last sync without errors is shown and none when there was none`() {
        assertNull(viewModel().currentState.lastSuccessAt)
        completeSync("bad", "completed_with_errors")
        assertNull(viewModel().currentState.lastSuccessAt)

        completeSync("good", "completed")

        assertNotNull(viewModel().currentState.lastSuccessAt)
    }

    @Test
    fun `a finished sync and a new change are shown without reopening`() {
        val vm = viewModel()

        bed.queue("new")
        bed.stateHolder.refreshCounts()
        assertEquals(1, vm.currentState.waiting)

        completeSync("good", "completed")
        bed.eventBus.tryEmit(AppEvent.SyncCompleted(pushed = 0, pulled = 0, failed = 0, conflicts = 0))
        assertNotNull(vm.currentState.lastSuccessAt)
    }

    @Test
    fun `a running sync is shown`() {
        val vm = viewModel()

        bed.stateHolder.setSyncing(true)
        assertEquals(true, vm.currentState.isSyncing)

        bed.stateHolder.setSyncing(false)
        assertEquals(false, vm.currentState.isSyncing)
    }

    @Test
    fun `sync now asks for a sync`() {
        viewModel().onIntent(SyncIntent.SyncNow)

        assertEquals(1, syncRequests)
    }

    @Test
    fun `try again queues the failed changes and asks for a sync`() {
        bed.queue("failed")
        bed.outboxDao.updateStatus("failed", "failed", "no")
        val vm = viewModel()

        vm.onIntent(SyncIntent.RetryFailed)

        assertEquals("pending", bed.statusOf("failed"))
        assertEquals(0, vm.currentState.failed)
        assertEquals(1, vm.currentState.waiting)
        assertEquals(1, syncRequests)
    }
}
