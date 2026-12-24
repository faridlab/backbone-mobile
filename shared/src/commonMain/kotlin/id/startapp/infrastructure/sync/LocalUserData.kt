package id.startapp.infrastructure.sync

import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.database.DatabaseManager
import id.startapp.infrastructure.database.TransactionManager
import id.startapp.infrastructure.storage.KeyValueStorage
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The data the app keeps on the device for the signed-in user.
 */
class LocalUserData(
    private val syncEngine: SyncEngine,
    private val entityRegistry: SyncEntityRegistry,
    private val keyValueStorage: KeyValueStorage,
    private val syncStateHolder: SyncStateHolder,
    private val clearImages: () -> Unit,
) {

    /**
     * Delete the rows of every local table, the time of the last pull per registered entity type and
     * the cached pictures, which may show things only this user may see. Without this the next user of
     * the device sees the previous user's data, sends their changes, and pulls only what changed
     * since their last sync.
     *
     * **Changes that were not sent yet are deleted and cannot be recovered.** They belong to
     * the user who is leaving and cannot be sent without that user's session. An app that wants
     * to keep them must sync, or warn the user, before calling this; [SyncStateHolder.state]
     * has the number of pending changes.
     *
     * A running sync is stopped first, so it cannot write old data back afterwards. The device
     * ID stays, because it identifies the device and not the user.
     *
     * @return an error when the database or the pictures could not be cleared, so data may still be there
     */
    suspend fun clear(): Result<Unit> = syncEngine.withSyncStopped {
        entityRegistry.getEntityTypes().forEach { keyValueStorage.remove(SyncEngine.lastSyncKey(it)) }
        val cleared = TransactionManager.transactionResult<Unit> {
            DatabaseManager.getDatabase().userDataQueriesQueries.clearUserData()
        }
        val imagesCleared = clearCachedImages()
        syncStateHolder.refreshCounts()
        if (cleared is Result.Error) cleared else imagesCleared
    }

    // Whatever goes wrong, the caller must hear that pictures may still be there.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun clearCachedImages(): Result<Unit> = try {
        withContext(Dispatchers.Default) { clearImages() }
        Result.Success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.Error(NetworkError.DatabaseError(e.message))
    }
}
