package id.startapp.infrastructure.sync

import app.cash.sqldelight.db.QueryResult
import id.startapp.infrastructure.database.DatabaseManager
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Tests what the local database really holds, and what happens when the key cannot be used. */
class StoredRecordEncryptionTest {

    private val bed = SyncTestBed()

    @AfterTest
    fun tearDown() = bed.close()

    @Test
    fun `no table holds a record as readable text`() {
        bed.cacheDao.put(CACHE_KEY, SECRET, ttlMs = 60_000)
        bed.queueSecret("change")
        bed.conflictDao.addConflict("c", SyncTestBed.ENTITY_TYPE, "1", SECRET, SECRET, 1, 2)

        STORED_COLUMNS.forEach { column ->
            val stored = checkNotNull(textIn(column)) { "nothing stored in $column" }
            assertFalse("Ann" in stored, "$column holds $stored")
        }
        assertEquals(SECRET, bed.cacheDao.getIfValid(CACHE_KEY))
        assertEquals(SECRET, bed.outboxDao.getPending().single().payload)
        val conflict = bed.conflictDao.getUnresolved().single()
        assertEquals(listOf<String?>(SECRET, SECRET), listOf(conflict.localData, conflict.serverData))
    }

    @Test
    fun `nothing is stored when encryption fails`() {
        bed.crypto.keyAvailable = false

        assertFails { bed.cacheDao.put(CACHE_KEY, SECRET, ttlMs = 60_000) }
        assertFails { bed.queueSecret("change") }
        assertFails { bed.conflictDao.addConflict("c", SyncTestBed.ENTITY_TYPE, "1", SECRET, SECRET, 1, 2) }

        STORED_COLUMNS.forEach { assertNull(textIn(it), it) }
    }

    @Test
    fun `a cached record that cannot be decrypted is a cache miss`() {
        bed.cacheDao.put(CACHE_KEY, SECRET, ttlMs = 60_000)
        bed.crypto.keyAvailable = false

        assertNull(bed.cacheDao.getIfValid(CACHE_KEY))
        assertNull(bed.cacheDao.getAny(CACHE_KEY))
    }

    @Test
    fun `text stored before encryption was in use can still be read`() {
        bed.queueSecret("change")
        DatabaseManager.getDriver().execute(null, "UPDATE sync_outbox SET payload = '$SECRET'", 0)

        assertEquals(SECRET, bed.outboxDao.getPending().single().payload)
    }

    @Test
    fun `an unsent change is kept while the key is out of reach and sent once it is back`() = runTest {
        val handler = FakeSyncHandler().also(bed.registry::register)
        bed.queueSecret("change")
        bed.crypto.keyAvailable = false
        bed.engine.performFullSync()
        assertEquals("pending", bed.statusOf("change"))

        bed.crypto.keyAvailable = true
        bed.engine.performFullSync()

        assertEquals(listOf("change"), handler.pushed.map { it.idempotencyKey })
    }

    @Test
    fun `a change that stays unreadable becomes failed and blocks no other record`() = runTest {
        val handler = FakeSyncHandler().also(bed.registry::register)
        bed.queueSecret("unreadable")
        DatabaseManager.getDriver().execute(null, "UPDATE sync_outbox SET payload = 'enc1:'", 0)
        bed.crypto.unreadable = ""
        bed.queue("later", entityId = "record")
        bed.queue("other")

        bed.engine.performFullSync()
        assertEquals(listOf("other"), handler.pushed.map { it.entityId })

        repeat(5) { bed.engine.performFullSync() }
        assertEquals("failed", bed.statusOf("unreadable"))
    }

    private fun SyncTestBed.queueSecret(id: String) = outboxDao.addEntry(
        id = id,
        entityType = SyncTestBed.ENTITY_TYPE,
        entityId = "record",
        operation = "UPDATE",
        payload = SECRET,
        priority = OutboxManager.PRIORITY_REFERENCE,
        deviceId = "device-1",
    )

    private fun textIn(column: String): String? = DatabaseManager.getDriver().executeQuery(
        identifier = null,
        sql = "SELECT ${column.substringAfter('.')} FROM ${column.substringBefore('.')}",
        mapper = { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getString(0) else null) },
        parameters = 0,
    ).value

    private companion object {
        const val CACHE_KEY = "notes:item:1"
        const val SECRET = """{"name":"Ann"}"""
        val STORED_COLUMNS = listOf(
            "entity_cache.json_data",
            "sync_outbox.payload",
            "sync_conflicts.local_data",
            "sync_conflicts.server_data",
        )
    }
}
