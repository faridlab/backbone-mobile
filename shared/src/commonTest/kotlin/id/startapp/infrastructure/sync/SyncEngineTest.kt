package id.startapp.infrastructure.sync

import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.apiCall
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Tests that [SyncEngine] neither loses, repeats nor reorders changes. */
class SyncEngineTest {

    private val bed = SyncTestBed()

    @AfterTest
    fun tearDown() = bed.close()

    @Test
    fun `an entry left syncing by a killed app is sent by the next sync`() = runTest {
        val handler = FakeSyncHandler().also(bed.registry::register)
        bed.queue("a")
        bed.outboxDao.markSyncing("a")

        bed.engine.performFullSync()

        assertEquals(listOf("a"), handler.pushed.map { it.entityId })
    }

    @Test
    fun `a lower priority number is sent first and equal priorities go oldest first`() = runTest {
        val handler = FakeSyncHandler().also(bed.registry::register)
        bed.queue("reference", priority = OutboxManager.PRIORITY_REFERENCE)
        bed.queue("payment 1", priority = OutboxManager.PRIORITY_PAYMENT)
        bed.queue("payment 2", priority = OutboxManager.PRIORITY_PAYMENT)
        bed.queue("status", priority = OutboxManager.PRIORITY_ORDER_STATUS)

        bed.engine.performFullSync()

        assertEquals(
            listOf("status", "payment 1", "payment 2", "reference"),
            handler.pushed.map { it.entityId },
        )
    }

    @Test
    fun `an urgent change does not overtake earlier changes to the same record`() = runTest {
        val handler = FakeSyncHandler().also(bed.registry::register)
        bed.queue("1", entityId = "other", priority = OutboxManager.PRIORITY_PAYMENT)
        bed.queue("2", entityId = "order", operation = "CREATE", priority = OutboxManager.PRIORITY_ORDER)
        bed.queue("3", entityId = "order", operation = "TRANSITION", priority = OutboxManager.PRIORITY_ORDER_STATUS)
        bed.queue("4", entityId = "order", operation = "UPDATE", priority = OutboxManager.PRIORITY_ORDER)

        bed.engine.performFullSync()

        assertEquals(
            listOf("order" to "CREATE", "order" to "TRANSITION", "other" to "UPDATE", "order" to "UPDATE"),
            handler.pushed.map { it.entityId to it.operation },
        )
    }

    @Test
    fun `later changes to a record wait while an earlier one is to be retried`() = runTest {
        val handler = FakeSyncHandler { push ->
            if (push.operation == "CREATE") Result.Error(NetworkError.ServerError(503)) else Result.Success(PushResult())
        }.also(bed.registry::register)
        bed.queue("1", entityId = "order", operation = "CREATE")
        bed.queue("2", entityId = "order")
        bed.queue("3", entityId = "other")

        bed.engine.performFullSync()

        assertEquals(listOf("order", "other"), handler.pushed.map { it.entityId })
        assertEquals("pending", bed.statusOf("2"))
    }

    @Test
    fun `two syncs at once send each entry once`() = runTest {
        val handler = FakeSyncHandler {
            delay(100)
            Result.Success(PushResult())
        }.also(bed.registry::register)
        bed.queue("a")
        bed.queue("b")

        listOf(async { bed.engine.performFullSync() }, async { bed.engine.performFullSync() }).awaitAll()

        assertEquals(listOf("a", "b"), handler.pushed.map { it.entityId })
    }

    @Test
    fun `an entry queued during a sync is sent by the sync requested meanwhile`() = runTest {
        val handler = FakeSyncHandler {
            delay(100)
            Result.Success(PushResult())
        }.also(bed.registry::register)
        bed.queue("a")

        val first = launch { bed.engine.performFullSync() }
        runCurrent()
        bed.queue("b")
        bed.engine.performFullSync()
        first.join()

        assertEquals(listOf("a", "b"), handler.pushed.map { it.entityId })
    }

    @Test
    fun `an entry is sent with the same key each time`() = runTest {
        var online = false
        val handler = FakeSyncHandler {
            if (online) Result.Success(PushResult()) else Result.Error(NetworkError.TimeoutError())
        }.also(bed.registry::register)
        bed.queue("row-1", entityId = "a")

        bed.engine.performFullSync()
        online = true
        bed.engine.performFullSync()

        assertEquals(listOf<String?>("row-1", "row-1"), handler.pushed.map { it.idempotencyKey })
    }

    @Test
    fun `a handler that knows nothing of the key still gets the entry`() = runTest {
        val sent = mutableListOf<String>()
        bed.registry.register(object : SyncEntityHandler {
            override val entityType = SyncTestBed.ENTITY_TYPE

            override suspend fun push(operation: String, entityId: String, payload: String): Result<PushResult> {
                sent += entityId
                return Result.Success(PushResult())
            }

            override suspend fun pull(sinceMs: Long, page: Int, excludeDevice: String?): Result<PullResult> =
                Result.Success(PullResult())
        })
        bed.queue("a")

        bed.engine.performFullSync()

        assertEquals(listOf("a"), sent)
    }

    @Test
    fun `sending stops at the first connectivity error`() = runTest {
        val handler = FakeSyncHandler { Result.Error(NetworkError.ConnectivityError()) }.also(bed.registry::register)
        bed.queue("a")
        bed.queue("b")

        bed.engine.performFullSync()

        assertEquals(listOf("a"), handler.pushed.map { it.entityId })
        assertEquals("pending", bed.statusOf("a"))
        assertEquals("pending", bed.statusOf("b"))
    }

    @Test
    fun `being offline for many syncs does not use up the retries`() = runTest {
        FakeSyncHandler { Result.Error(NetworkError.ConnectivityError()) }.also(bed.registry::register)
        bed.queue("a")

        repeat(10) { bed.engine.performFullSync() }

        assertEquals("pending", bed.statusOf("a"))
    }

    @Test
    fun `an ended session keeps every change until the user has signed in again`() =
        keepsChangesWhile(NetworkError.Unauthorized())

    @Test
    fun `a rate limit keeps every change until the server accepts requests again`() =
        keepsChangesWhile(NetworkError.TooManyRequests(retryAfterSeconds = 60))

    /** The server refuses every request with [refusal] for more syncs than an entry has retries. */
    private fun keepsChangesWhile(refusal: NetworkError) = runTest {
        var refusing = true
        val handler = FakeSyncHandler {
            if (refusing) Result.Error(refusal) else Result.Success(PushResult())
        }.also(bed.registry::register)
        bed.queue("a")
        bed.queue("b")

        repeat(10) { bed.engine.performFullSync() }
        assertEquals(List(10) { "a" }, handler.pushed.map { it.entityId })
        assertEquals(listOf<String?>("pending", "pending"), listOf(bed.statusOf("a"), bed.statusOf("b")))

        refusing = false
        handler.pushed.clear()
        bed.engine.performFullSync()
        assertEquals(listOf("a", "b"), handler.pushed.map { it.entityId })
    }

    @Test
    fun `a change that used up its retries is sent after the user retries it`() = runTest {
        var broken = true
        FakeSyncHandler {
            if (broken) Result.Error(NetworkError.ServerError(500)) else Result.Success(PushResult())
        }.also(bed.registry::register)
        bed.queue("a")
        repeat(5) { bed.engine.performFullSync() }
        assertEquals("failed", bed.statusOf("a"))

        broken = false
        bed.outbox.retryAllFailed()
        bed.engine.performFullSync()

        assertEquals(0, bed.outboxDao.countPending())
    }

    @Test
    fun `a handler that throws does not block the entries behind it`() = runTest {
        val handler = FakeSyncHandler { push ->
            check(push.entityId != "broken")
            Result.Success(PushResult())
        }.also(bed.registry::register)
        bed.queue("broken")
        bed.queue("b")

        bed.engine.performFullSync()

        assertEquals(listOf("broken", "b"), handler.pushed.map { it.entityId })
        assertEquals("failed", bed.statusOf("broken"))
    }

    @Test
    fun `an entry the server never answers does not block the entries behind it`() = runTest {
        val handler = FakeSyncHandler { push ->
            apiCall {
                if (push.entityId == "slow") throw HttpRequestTimeoutException("http://server/notes", 30_000)
                PushResult()
            }
        }.also(bed.registry::register)
        bed.queue("slow")
        bed.queue("b")

        bed.engine.performFullSync()

        assertEquals(listOf("slow", "b"), handler.pushed.map { it.entityId })
        assertEquals("pending", bed.statusOf("slow"))
    }

    @Test
    fun `an entry being sent when the sync is cancelled is sent by the next sync`() = runTest {
        val handler = FakeSyncHandler {
            apiCall {
                delay(100)
                PushResult()
            }
        }.also(bed.registry::register)
        bed.queue("a")

        val sync = launch { bed.engine.performFullSync() }
        runCurrent()
        sync.cancelAndJoin()
        bed.engine.performFullSync()

        assertEquals(listOf("a", "a"), handler.pushed.map { it.entityId })
    }

    @Test
    fun `the next pull covers the time this pull took`() = runTest {
        var firstPageAt = 0L
        FakeSyncHandler(onPull = { page ->
            if (page == 1) {
                firstPageAt = Clock.System.now().toEpochMilliseconds()
                while (Clock.System.now().toEpochMilliseconds() <= firstPageAt) Unit
            }
            PullResult(hasMore = page == 1)
        }).also(bed.registry::register)

        bed.engine.performFullSync()

        val lastSync = assertNotNull(bed.storage.getLong(SyncTestBed.LAST_SYNC_KEY))
        assertTrue(lastSync <= firstPageAt, "last sync $lastSync is after the first page at $firstPageAt")
    }
}
