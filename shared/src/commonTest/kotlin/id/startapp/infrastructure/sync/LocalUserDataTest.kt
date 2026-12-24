package id.startapp.infrastructure.sync

import id.startapp.domain.types.Result
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class LocalUserDataTest {

    private val bed = SyncTestBed()

    @AfterTest
    fun tearDown() = bed.close()

    @Test
    fun `clear leaves nothing of the previous user but keeps the device id`() = runTest {
        bed.registry.register(FakeSyncHandler())
        bed.engine.performFullSync()
        val deviceId = bed.outbox.getDeviceId()
        bed.cacheDao.put("notes:item:1", "{}", ttlMs = 60_000)
        bed.queue("pending")
        bed.queue("failed")
        bed.outbox.markFailed("failed", "refused")
        bed.conflictDao.addConflict("c", SyncTestBed.ENTITY_TYPE, "1", "{}", "{}", 1, 2)

        assertIs<Result.Success<Unit>>(bed.localUserData.clear())

        assertNull(bed.cacheDao.getAny("notes:item:1"))
        assertEquals(0, bed.outboxDao.countPending())
        assertEquals(0, bed.conflictDao.countUnresolved())
        assertNull(bed.storage.getLong(SyncTestBed.LAST_SYNC_KEY))
        assertEquals(deviceId, bed.outbox.getDeviceId())
    }

    @Test
    fun `syncs running or waiting cannot write data back after clear`() = runTest {
        bed.registry.register(
            FakeSyncHandler(onPull = {
                delay(1_000)
                bed.cacheDao.put("notes:item:1", "{}", ttlMs = 60_000)
                PullResult(upsertedCount = 1)
            }),
        )
        val syncs = List(3) { async { bed.engine.performFullSync() } }
        runCurrent()

        bed.localUserData.clear()

        assertEquals(List(3) { 0 }, syncs.awaitAll().map { it.updatedCount })
        assertNull(bed.cacheDao.getAny("notes:item:1"))
        assertNull(bed.storage.getLong(SyncTestBed.LAST_SYNC_KEY))
    }

    @Test
    fun `clear reports a database it could not clear`() = runTest {
        bed.close()

        assertIs<Result.Error>(bed.localUserData.clear())
    }
}
