package id.startapp.infrastructure.sync

import app.cash.sqldelight.db.QueryResult
import id.startapp.domain.types.Result
import id.startapp.infrastructure.database.DatabaseManager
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
    fun `clear deletes the cached pictures`() = runTest {
        var cleared = 0
        bed.clearImages = { cleared++ }

        assertIs<Result.Success<Unit>>(bed.localUserData.clear())

        assertEquals(1, cleared)
    }

    @Test
    fun `clear reports pictures it could not delete and still empties the database`() = runTest {
        bed.clearImages = { error("disk") }
        bed.cacheDao.put("notes:item:1", "{}", ttlMs = 60_000)

        assertIs<Result.Error>(bed.localUserData.clear())

        assertNull(bed.cacheDao.getAny("notes:item:1"))
    }

    @Test
    fun `what clear would lose includes failed and conflicting changes`() {
        bed.queue("pending")
        bed.queue("failed")
        bed.outbox.markFailed("failed", "refused")
        bed.queue("conflicting")
        bed.outbox.markConflict("conflicting")
        bed.conflictDao.addConflict("c", SyncTestBed.ENTITY_TYPE, "1", "{}", "{}", 1, 2)

        bed.stateHolder.refreshCounts()

        assertEquals(3, bed.stateHolder.state.value.unsavedCount)
    }

    @Test
    fun `clear empties every table of the database`() = runTest {
        bed.cacheDao.put("notes:item:1", "{}", ttlMs = 60_000)
        bed.queue("pending")
        bed.conflictDao.addConflict("c", SyncTestBed.ENTITY_TYPE, "1", "{}", "{}", 1, 2)
        execute("INSERT INTO sync_history(id, started_at, trigger_type, status) VALUES ('h', 1, 'auto', 'success')")
        // A photo still waiting to be uploaded
        execute("INSERT INTO media_cache VALUES ('u', '/photo.jpg', 1, 1, 'notes', '1', 'photo', 0)")
        execute("INSERT INTO todo(id, title, created_at, updated_at, synced_at) VALUES ('t', 'Call', 1, 1, 0)")
        // Fails for a table this test does not fill, which clear() may have forgotten as well
        assertEquals(emptyList(), tables().filter { rowsIn(it) == 0L })

        assertIs<Result.Success<Unit>>(bed.localUserData.clear())

        assertEquals(emptyList(), tables().filter { rowsIn(it) > 0L })
    }

    private fun execute(sql: String) {
        DatabaseManager.getDriver().execute(null, sql, 0)
    }

    private fun tables(): List<String> = DatabaseManager.getDriver().executeQuery(
        identifier = null,
        sql = "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%'",
        mapper = { cursor ->
            QueryResult.Value(buildList { while (cursor.next().value) add(checkNotNull(cursor.getString(0))) })
        },
        parameters = 0,
    ).value

    private fun rowsIn(table: String): Long = DatabaseManager.getDriver().executeQuery(
        identifier = null,
        sql = "SELECT COUNT(*) FROM $table",
        mapper = { cursor ->
            cursor.next()
            QueryResult.Value(checkNotNull(cursor.getLong(0)))
        },
        parameters = 0,
    ).value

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
