package id.startapp.infrastructure.sync

import id.startapp.domain.types.Result
import id.startapp.infrastructure.database.TransactionManager
import id.startapp.infrastructure.database.dao.CacheDao
import id.startapp.infrastructure.database.dao.ConflictDao
import id.startapp.infrastructure.database.dao.OutboxDao
import id.startapp.infrastructure.storage.KeyValueStorage

/**
 * The data the sync engine and the offline cache keep on the device for the signed-in user.
 */
class LocalUserData(
    private val syncEngine: SyncEngine,
    private val cacheDao: CacheDao,
    private val outboxDao: OutboxDao,
    private val conflictDao: ConflictDao,
    private val entityRegistry: SyncEntityRegistry,
    private val keyValueStorage: KeyValueStorage,
    private val syncStateHolder: SyncStateHolder,
) {

    /**
     * Delete the entity cache, the outbox, the recorded conflicts and the time of the last pull
     * per registered entity type. Without this the next user of the device sees the previous
     * user's data, sends their changes, and pulls only what changed since their last sync.
     *
     * **Changes that were not sent yet are deleted and cannot be recovered.** They belong to
     * the user who is leaving and cannot be sent without that user's session. An app that wants
     * to keep them must sync, or warn the user, before calling this; [SyncStateHolder.state]
     * has the number of pending changes.
     *
     * A running sync is stopped first, so it cannot write old data back afterwards. The device
     * ID stays, because it identifies the device and not the user.
     *
     * @return an error when the database could not be cleared, so data may still be there
     */
    suspend fun clear(): Result<Unit> = syncEngine.withSyncStopped {
        entityRegistry.getEntityTypes().forEach { keyValueStorage.remove(SyncEngine.lastSyncKey(it)) }
        val cleared = TransactionManager.transactionResult {
            cacheDao.clearAll()
            outboxDao.deleteAll()
            conflictDao.deleteAll()
        }
        syncStateHolder.refreshCounts()
        cleared
    }
}
