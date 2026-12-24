package id.startapp.infrastructure.sync

import id.startapp.infrastructure.database.dao.OutboxDao
import id.startapp.infrastructure.database.dao.OutboxEntry
import id.startapp.infrastructure.events.AppEvent
import id.startapp.infrastructure.events.AppEventBus
import id.startapp.infrastructure.network.ConnectivityMonitor
import id.startapp.infrastructure.network.ConnectivityStatus
import id.startapp.infrastructure.storage.KeyValueStorage
import kotlinx.datetime.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Manages the offline write queue (outbox pattern).
 *
 * Enqueues local mutations for deferred sync to the server.
 * When online, triggers immediate processing via [SyncEngine].
 */
class OutboxManager(
    private val outboxDao: OutboxDao,
    private val connectivityMonitor: ConnectivityMonitor,
    private val keyValueStorage: KeyValueStorage,
    private val appEventBus: AppEventBus,
    private val syncStateHolder: SyncStateHolder,
) {
    companion object {
        const val KEY_DEVICE_ID = "device_id"

        // Sync priorities (lower = higher priority)
        // The lowest number is sent first.
        const val PRIORITY_URGENT = 0
        const val PRIORITY_HIGH = 1
        const val PRIORITY_NORMAL = 2
        const val PRIORITY_MEDIA = 5
        const val PRIORITY_REFERENCE = 9
    }

    /**
     * Enqueue a mutation for deferred sync.
     *
     * @param entityType Entity type (e.g., "todos", "profiles")
     * @param entityId Entity ID (local UUID for creates, server ID for updates)
     * @param operation Operation type: "CREATE", "UPDATE", "DELETE", "TRANSITION"
     * @param payload Serialized JSON of the mutation request
     * @param priority Sync priority (0 = highest)
     */
    @OptIn(ExperimentalUuidApi::class)
    suspend fun enqueue(
        entityType: String,
        entityId: String,
        operation: String,
        payload: String,
        priority: Int = PRIORITY_REFERENCE,
    ) {
        val id = Uuid.random().toString()
        val deviceId = getOrCreateDeviceId()

        outboxDao.addEntry(
            id = id,
            entityType = entityType,
            entityId = entityId,
            operation = operation,
            payload = payload,
            priority = priority,
            deviceId = deviceId,
        )

        val pendingCount = outboxDao.countPending()
        syncStateHolder.refreshCounts()
        appEventBus.tryEmit(AppEvent.OutboxUpdated(pendingCount))
    }

    /**
     * Get all pending entries, most urgent first; entries for one record keep their order.
     */
    fun getPending(): List<OutboxEntry> = outboxDao.getPending()

    /**
     * Get entries by status.
     */
    fun getByStatus(status: String): List<OutboxEntry> = outboxDao.getByStatus(status)

    /** How many entries have [status]. */
    fun countByStatus(status: String): Long = outboxDao.countByStatus(status)

    /** How many entries the server does not have yet: waiting, being sent or failed. */
    fun countUnsent(): Long = outboxDao.countPending()

    /**
     * Mark an entry as syncing (in progress).
     */
    fun markSyncing(id: String) = outboxDao.markSyncing(id)

    /**
     * Put entries that were being sent back in the queue, without counting a retry.
     *
     * Only safe while no sync cycle is sending: an entry in flight would be sent again.
     */
    fun returnSyncingToPending() = outboxDao.returnSyncingToPending()

    /**
     * Mark an entry as successfully synced.
     */
    fun markSynced(id: String) {
        outboxDao.markSynced(id)
        syncStateHolder.refreshCounts()
    }

    /**
     * Mark an entry as failed with error message.
     */
    fun markFailed(id: String, errorMessage: String) {
        outboxDao.updateStatus(id, "failed", errorMessage)
        syncStateHolder.refreshCounts()
    }

    /**
     * Mark an entry as conflict (moved to sync_conflicts table).
     */
    fun markConflict(id: String) {
        outboxDao.updateStatus(id, "conflict", "Version conflict detected")
        syncStateHolder.refreshCounts()
    }

    /**
     * Increment retry count and reset to pending for next attempt.
     */
    fun incrementRetry(id: String) = outboxDao.incrementRetry(id)

    /**
     * Discard a specific entry (user action).
     */
    fun discard(id: String) {
        outboxDao.deleteById(id)
        syncStateHolder.refreshCounts()
    }

    /**
     * Discard all failed entries.
     */
    fun discardAllFailed() {
        val failed = outboxDao.getByStatus("failed")
        for (entry in failed) {
            outboxDao.deleteById(entry.id)
        }
        syncStateHolder.refreshCounts()
    }

    /**
     * Put all failed entries back in the queue with all their retries.
     */
    fun retryAllFailed() {
        outboxDao.returnFailedToPending()
        syncStateHolder.refreshCounts()
    }

    /**
     * Clean up all synced entries.
     */
    fun cleanupSynced() {
        outboxDao.deleteSynced()
    }

    /**
     * Replace local entity ID with server-assigned ID after CREATE sync.
     */
    fun replaceEntityId(oldId: String, newId: String, entityType: String) {
        outboxDao.updateEntityId(oldId, newId, entityType)
    }

    /**
     * Check if currently online and sync should be attempted.
     */
    fun isOnline(): Boolean =
        connectivityMonitor.status.value != ConnectivityStatus.OFFLINE

    /**
     * Get the persistent device ID (creates one if needed).
     * Public for use by app initialization (device identity headers).
     */
    suspend fun getDeviceId(): String = getOrCreateDeviceId()

    @OptIn(ExperimentalUuidApi::class)
    private suspend fun getOrCreateDeviceId(): String {
        val existing = keyValueStorage.getString(KEY_DEVICE_ID)
        if (existing != null) return existing

        val newId = Uuid.random().toString()
        keyValueStorage.putString(KEY_DEVICE_ID, newId)
        return newId
    }
}
