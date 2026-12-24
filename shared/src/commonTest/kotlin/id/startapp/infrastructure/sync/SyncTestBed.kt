package id.startapp.infrastructure.sync

import id.startapp.domain.types.Result
import id.startapp.infrastructure.crypto.FakeCrypto
import id.startapp.infrastructure.database.DatabaseManager
import id.startapp.infrastructure.database.dao.CacheDao
import id.startapp.infrastructure.database.dao.ConflictDao
import id.startapp.infrastructure.database.dao.OutboxDao
import id.startapp.infrastructure.database.dao.SyncHistoryDao
import id.startapp.infrastructure.events.AppEventBus
import id.startapp.infrastructure.repository.FakeKeyValueStorage
import id.startapp.presentation.screens.account.SyncViewModel
import kotlinx.coroutines.Dispatchers

/** The real sync classes over an in-memory database; only the server and key-value storage are fake. */
class SyncTestBed {
    init {
        DatabaseManager.close()
        DatabaseManager.initDriver(createInMemoryDriver())
    }

    val storage = FakeKeyValueStorage()
    val crypto = FakeCrypto()
    val cipher = crypto.cipher()
    val outboxDao = OutboxDao(cipher)
    val cacheDao = CacheDao(cipher)
    val conflictDao = ConflictDao(cipher)
    val registry = SyncEntityRegistry()
    val eventBus = AppEventBus()
    val stateHolder = SyncStateHolder(createOnlineConnectivityMonitor(), outboxDao, conflictDao)
    val outbox = OutboxManager(outboxDao, createOnlineConnectivityMonitor(), storage, eventBus, stateHolder)
    val history = SyncHistoryDao()
    val engine = SyncEngine(outbox, conflictDao, history, registry, storage, stateHolder, eventBus)
    var clearImages: () -> Unit = {}
    val localUserData = LocalUserData(engine, registry, storage, stateHolder) { clearImages() }

    fun close() = DatabaseManager.close()

    fun queue(
        id: String,
        entityId: String = id,
        operation: String = "UPDATE",
        priority: Int = OutboxManager.PRIORITY_REFERENCE,
        entityType: String = ENTITY_TYPE,
    ) = outboxDao.addEntry(id, entityType, entityId, operation, "{}", priority, "device-1")

    fun statusOf(id: String): String? =
        listOf("pending", "syncing", "failed", "conflict", "synced")
            .firstOrNull { status -> outboxDao.getByStatus(status).any { it.id == id } }

    companion object {
        const val ENTITY_TYPE = "notes"
        const val LAST_SYNC_KEY = "last_sync_$ENTITY_TYPE"
    }
}

/** A server that answers what the test tells it to and remembers what it was sent. */
class FakeSyncHandler(
    override val entityType: String = SyncTestBed.ENTITY_TYPE,
    private val onPull: suspend (page: Int) -> PullResult = { PullResult() },
    private val onPush: suspend (Pushed) -> Result<PushResult> = { Result.Success(PushResult()) },
) : SyncEntityHandler {

    data class Pushed(val operation: String, val entityId: String, val idempotencyKey: String?)

    val pushed = mutableListOf<Pushed>()

    override suspend fun push(operation: String, entityId: String, payload: String): Result<PushResult> =
        record(Pushed(operation, entityId, idempotencyKey = null))

    override suspend fun push(
        operation: String,
        entityId: String,
        payload: String,
        idempotencyKey: String,
    ): Result<PushResult> = record(Pushed(operation, entityId, idempotencyKey))

    override suspend fun pull(sinceMs: Long, page: Int, excludeDevice: String?): Result<PullResult> =
        Result.Success(onPull(page))

    private suspend fun record(push: Pushed): Result<PushResult> {
        pushed += push
        return onPush(push)
    }
}

/** The Account tab's sync status over this database. */
fun SyncTestBed.syncViewModel(requestSync: () -> Unit = {}) = SyncViewModel(
    outbox = outbox,
    conflicts = conflictDao,
    history = history,
    syncState = stateHolder.state,
    events = eventBus.events,
    requestSync = requestSync,
    context = Dispatchers.Unconfined,
)
