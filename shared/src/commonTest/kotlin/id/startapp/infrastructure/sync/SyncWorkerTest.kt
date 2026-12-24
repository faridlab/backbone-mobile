package id.startapp.infrastructure.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class SyncWorkerTest {

    private val bed = SyncTestBed()
    private var hasSession = false
    private val worker = SyncWorker(bed.cacheDao, bed.engine) { hasSession }

    @Test
    fun `a periodic run sends nothing without a session and the changes stay queued`() = runTest {
        val server = FakeSyncHandler()
        bed.registry.register(server)
        bed.queue("a", operation = "CREATE")

        worker.performSync()

        assertEquals(0, server.pushed.size)
        assertEquals(1, bed.outbox.countUnsent())

        hasSession = true
        worker.performSync()

        assertEquals(1, server.pushed.size)
        assertEquals(0, bed.outbox.countUnsent())
    }
}
