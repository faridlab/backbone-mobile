package id.startapp.infrastructure.sync

import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.database.dao.ConflictDao
import id.startapp.infrastructure.database.dao.OutboxEntry
import id.startapp.infrastructure.database.dao.SyncHistoryDao
import id.startapp.infrastructure.events.AppEvent
import id.startapp.infrastructure.events.AppEventBus
import id.startapp.infrastructure.network.apiCall
import id.startapp.infrastructure.storage.KeyValueStorage
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.datetime.Clock
import kotlin.concurrent.Volatile
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Full sync orchestrator: PUSH outbox -> PULL delta -> RESOLVE conflicts.
 *
 * Called by [SyncWorker] during background sync, on-connect sync,
 * or manual "Sinkronkan Sekarang" triggers.
 */
class SyncEngine(
    private val outboxManager: OutboxManager,
    private val conflictDao: ConflictDao,
    private val syncHistoryDao: SyncHistoryDao,
    private val entityRegistry: SyncEntityRegistry,
    private val keyValueStorage: KeyValueStorage,
    private val syncStateHolder: SyncStateHolder,
    private val appEventBus: AppEventBus,
) {
    companion object {
        private const val MAX_RETRIES = 5

        /** Storage key for the time an entity type was last pulled. */
        internal fun lastSyncKey(entityType: String): String = "last_sync_$entityType"
    }

    /** Held for a whole sync cycle: two cycles at once would push the same entries twice. */
    private val cycleLock = Mutex()

    @Volatile
    private var runningCycle: Job? = null

    /**
     * Perform a full sync cycle: push + pull + resolve.
     *
     * Cycles never overlap. A call made while one is running waits and then runs its own, so
     * entries queued after the running cycle read the outbox are not left for a later trigger.
     *
     * @param triggerType Trigger source for history logging
     * @return Aggregated sync result, all zero when [withSyncStopped] stopped the cycle
     */
    suspend fun performFullSync(triggerType: String = "auto"): SyncResult = cycleLock.withLock {
        coroutineScope {
            val cycle = async { runCycle(triggerType) }
            runningCycle = cycle
            try {
                cycle.await()
            } catch (_: CancellationException) {
                // Either this caller was cancelled, or only the cycle was.
                ensureActive()
                SyncResult(updatedCount = 0, failedCount = 0, timestamp = Clock.System.now().toEpochMilliseconds())
            } finally {
                runningCycle = null
            }
        }
    }

    /**
     * Stop the running sync cycle, then run [block] with no other cycle able to start.
     *
     * Runs to the end even when the caller is cancelled.
     */
    suspend fun <T> withSyncStopped(block: suspend () -> T): T = withContext(NonCancellable) {
        // Callers already waiting to sync get the lock before this does, so stop each in turn.
        while (!cycleLock.tryLock()) {
            runningCycle?.cancelAndJoin()
            yield()
        }
        try {
            block()
        } finally {
            cycleLock.unlock()
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    private suspend fun runCycle(triggerType: String): SyncResult {
        val historyId = Uuid.random().toString()
        syncHistoryDao.startSync(historyId, triggerType)
        syncStateHolder.setSyncing(true)

        var totalPushed = 0
        var totalPulled = 0
        var totalFailed = 0
        var totalConflicts = 0
        val idMapper = LocalIdMapper()

        try {
            // Phase 1: PUSH - Process outbox entries
            val pushResult = pushOutbox(idMapper)
            totalPushed = pushResult.pushed
            totalFailed += pushResult.failed
            totalConflicts += pushResult.conflicts

            // Phase 2: PULL - Fetch remote changes
            val pullResult = pullRemoteChanges()
            totalPulled = pullResult.pulled
            totalFailed += pullResult.failed

            // Phase 3: RESOLVE - Update conflict count
            syncStateHolder.refreshCounts()

            // Cleanup synced entries and old records
            outboxManager.cleanupSynced()
            cleanupOldRecords()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            totalFailed++
        } finally {
            syncStateHolder.setSyncing(false)
            idMapper.clear()
        }

        val now = Clock.System.now().toEpochMilliseconds()
        syncStateHolder.setLastSyncAt(now)

        syncHistoryDao.completeSync(
            id = historyId,
            totalPushed = totalPushed.toLong(),
            totalPulled = totalPulled.toLong(),
            totalFailed = totalFailed.toLong(),
            totalConflicts = totalConflicts.toLong(),
            details = null,
            status = if (totalFailed == 0) "completed" else "completed_with_errors",
        )

        val result = SyncResult(
            updatedCount = totalPushed + totalPulled,
            failedCount = totalFailed,
            timestamp = now,
        )

        appEventBus.tryEmit(
            AppEvent.SyncCompleted(
                pushed = totalPushed,
                pulled = totalPulled,
                failed = totalFailed,
                conflicts = totalConflicts,
            )
        )

        return result
    }

    /**
     * PUSH phase: Process all pending outbox entries.
     */
    @OptIn(ExperimentalUuidApi::class)
    private suspend fun pushOutbox(idMapper: LocalIdMapper): PushPhaseResult {
        // No other cycle can be sending now, so an entry still marked as syncing was left by a
        // cycle that never finished, for example because the app was killed.
        outboxManager.returnSyncingToPending()

        val pending = outboxManager.getPending()
        val waitingForRetry = mutableSetOf<Pair<String, String>>()
        var pushed = 0
        var failed = 0
        var conflicts = 0

        for (entry in pending) {
            // An earlier change to this record is still to be retried; sending this one now
            // would put them on the server in the wrong order.
            val record = entry.entityType to entry.entityId
            if (record in waitingForRetry) continue

            // Skip entries that exceeded max retries
            if (entry.retryCount >= MAX_RETRIES) {
                outboxManager.markFailed(entry.id, "Max retries ($MAX_RETRIES) exceeded")
                failed++
                continue
            }

            val handler = entityRegistry.getHandler(entry.entityType)
            if (handler == null) {
                outboxManager.markFailed(entry.id, "No sync handler for ${entry.entityType}")
                failed++
                continue
            }

            val payload = entry.payload
            if (payload == null) {
                // The key may only be out of reach for now, so try again before giving up. Later
                // changes to this record have to wait for this one.
                outboxManager.incrementRetry(entry.id)
                waitingForRetry += record
                failed++
                continue
            }

            outboxManager.markSyncing(entry.id)

            // Resolve entity ID in case it was a local UUID that got mapped
            val resolvedEntityId = idMapper.resolve(entry.entityId)

            when (val result = handler.pushOrError(entry, resolvedEntityId, payload)) {
                is Result.Success -> {
                    outboxManager.markSynced(entry.id)
                    pushed++

                    // Track local-to-server ID mapping for CREATEs
                    val serverId = result.data.serverId
                    if (entry.operation == "CREATE" && serverId != null && serverId != entry.entityId) {
                        idMapper.record(entry.entityId, serverId)
                        outboxManager.replaceEntityId(entry.entityId, serverId, entry.entityType)
                    }
                }
                is Result.Error -> {
                    handlePushError(entry, payload, result.error, idMapper)
                    when (result.error) {
                        is NetworkError.ConflictError -> conflicts++
                        else -> failed++
                    }
                    when (result.error) {
                        // The rest of the queue would fail the same way.
                        is NetworkError.ConnectivityError,
                        is NetworkError.Unauthorized,
                        is NetworkError.TooManyRequests -> break
                        is NetworkError.ServerError,
                        is NetworkError.TimeoutError -> waitingForRetry += record
                        else -> Unit
                    }
                }
            }
        }

        return PushPhaseResult(pushed, failed, conflicts)
    }

    /**
     * Send one entry, turning an exception into an error result. An exception that escaped
     * would end the cycle with the entry back at the head of the queue, and so block every
     * entry behind it on each sync.
     */
    private suspend fun SyncEntityHandler.pushOrError(
        entry: OutboxEntry,
        entityId: String,
        payload: String,
    ): Result<PushResult> {
        val call = apiCall { push(entry.operation, entityId, payload, idempotencyKey = entry.id) }
        val result = if (call is Result.Success) call.data else call as Result.Error
        if (result !is Result.Error) return result

        // apiCall turns cancellation into an ordinary error. A stopped sync says nothing about
        // the entry, so it must not be marked as failed; the next sync sends it again.
        currentCoroutineContext().ensureActive()

        // apiCall also reports a request that got no answer in time as a connectivity error. The
        // server can be reached, so only this entry is in trouble: it has to use up its retries
        // instead of stopping the queue every time.
        val cause = result.error.cause
        val timedOut = cause is HttpRequestTimeoutException || cause is SocketTimeoutException
        return if (timedOut) Result.Error(NetworkError.TimeoutError(cause)) else result
    }

    /**
     * Handle a push error based on the error type.
     */
    private fun handlePushError(entry: OutboxEntry, payload: String, error: NetworkError, idMapper: LocalIdMapper) {
        when (error) {
            is NetworkError.ConflictError -> recordConflict(entry, payload, error, idMapper)
            is NetworkError.ConnectivityError,
            is NetworkError.Unauthorized,
            is NetworkError.TooManyRequests -> {
                // No network, no session or a rate limit: leave as pending, will retry next cycle.
                // None of them says anything about the entry, so it must not use up its retries.
                outboxManager.returnSyncingToPending()
            }
            is NetworkError.ServerError,
            is NetworkError.TimeoutError -> {
                // Retryable server/timeout errors
                if (entry.retryCount < MAX_RETRIES - 1) {
                    outboxManager.incrementRetry(entry.id)
                } else {
                    outboxManager.markFailed(entry.id, error.message ?: "Server error after $MAX_RETRIES retries")
                }
            }
            is NetworkError.ValidationError,
            is NetworkError.Forbidden,
            is NetworkError.NotFound -> {
                // Non-retryable: mark as failed immediately
                outboxManager.markFailed(entry.id, error.message ?: "Non-retryable error")
            }
            else -> {
                // Unknown errors: mark failed (don't retry blindly)
                outboxManager.markFailed(entry.id, error.message ?: "Unknown sync error")
            }
        }
    }

    /** Keep both copies for the user to choose from. */
    @OptIn(ExperimentalUuidApi::class)
    private fun recordConflict(
        entry: OutboxEntry,
        payload: String,
        error: NetworkError.ConflictError,
        idMapper: LocalIdMapper,
    ) {
        try {
            conflictDao.addConflict(
                id = Uuid.random().toString(),
                entityType = entry.entityType,
                entityId = idMapper.resolve(entry.entityId),
                localData = payload,
                serverData = error.errorBody ?: "{}",
                localVersion = entry.version,
                serverVersion = entry.version + 1,
            )
            outboxManager.markConflict(entry.id)
            appEventBus.tryEmit(AppEvent.ConflictDetected(entry.entityType, entry.entityId))
        } catch (_: Exception) {
            // Conflict storage failed — mark as failed so user can retry
            outboxManager.markFailed(entry.id, "Conflict detected but failed to record for resolution")
        }
    }

    /**
     * Cleanup old resolved conflicts and sync history (retention policy).
     */
    private fun cleanupOldRecords() {
        try {
            val thirtyDaysAgo = Clock.System.now().toEpochMilliseconds() - (30L * 24 * 60 * 60 * 1000)
            conflictDao.deleteOldResolved(thirtyDaysAgo)

            val ninetyDaysAgo = Clock.System.now().toEpochMilliseconds() - (90L * 24 * 60 * 60 * 1000)
            syncHistoryDao.deleteOlderThan(ninetyDaysAgo)
        } catch (_: Exception) {
            // Cleanup failure is non-fatal
        }
    }

    /**
     * PULL phase: Fetch remote changes via delta sync.
     * Passes the current device ID to exclude own changes from results.
     */
    private suspend fun pullRemoteChanges(): PullPhaseResult {
        var totalPulled = 0
        var totalFailed = 0
        val excludeDevice = outboxManager.getDeviceId()

        for (entityType in entityRegistry.getEntityTypes()) {
            val handler = entityRegistry.getHandler(entityType) ?: continue
            val lastSyncKey = lastSyncKey(entityType)
            val lastSync = keyValueStorage.getLong(lastSyncKey) ?: 0L

            try {
                // Taken before the first page: a record that changes while later pages are being
                // fetched may be missing from them. The next pull has to cover that time again;
                // pulling a record twice does no harm.
                val pullStartedAt = Clock.System.now().toEpochMilliseconds()
                var page = 1
                var hasMore = true
                var pullSucceeded = true
                val maxPages = 100

                while (hasMore && page <= maxPages) {
                    when (val result = handler.pull(lastSync, page, excludeDevice)) {
                        is Result.Success -> {
                            totalPulled += result.data.upsertedCount
                            hasMore = result.data.hasMore
                            page++
                        }
                        is Result.Error -> {
                            totalFailed++
                            hasMore = false
                            pullSucceeded = false
                        }
                    }
                }

                // Only update timestamp when all pages fetched successfully
                if (pullSucceeded) {
                    keyValueStorage.putLong(lastSyncKey, pullStartedAt)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                totalFailed++
            }
        }

        return PullPhaseResult(totalPulled, totalFailed)
    }
}

private data class PushPhaseResult(val pushed: Int, val failed: Int, val conflicts: Int)
private data class PullPhaseResult(val pulled: Int, val failed: Int)
