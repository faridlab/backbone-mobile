package id.startapp.infrastructure.sync

import id.startapp.domain.types.Result
import id.startapp.infrastructure.database.DatabaseManager
import id.startapp.infrastructure.database.TransactionManager
import id.startapp.infrastructure.storage.KeyValueStorage

/**
 * The data the app keeps on the device for the signed-in user.
 */
class LocalUserData(
    private val syncEngine: SyncEngine,
    private val entityRegistry: SyncEntityRegistry,
    private val keyValueStorage: KeyValueStorage,
    private val syncStateHolder: SyncStateHolder,
) {

    /**
     * Delete the rows of every local table and the time of the last pull per registered entity type. Without this the next user of the device sees the previous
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
        val cleared = TransactionManager.transactionResult<Unit> {
            DatabaseManager.getDatabase().userDataQueriesQueries.clearUserData()
        }
        syncStateHolder.refreshCounts()
        cleared
    }
}
