package id.startapp.infrastructure.sync

/**
 * Cross-platform background sync manager.
 *
 * Runs a sync periodically and on request.
 *
 * - Android: WorkManager, also while the app is closed
 * - iOS: only while the app is running; iOS suspends it soon after it leaves the screen
 */
expect object BackgroundSyncManager {

    /** Whether the manager has been initialized. */
    val isInitialized: Boolean

    /** Whether periodic sync is currently scheduled. */
    val isSyncScheduled: Boolean

    /**
     * Initialize the background sync system.
     *
     * @param isDebug When true, logs operations to console
     */
    fun init(isDebug: Boolean = false)

    /**
     * Schedule periodic background sync.
     *
     * @param intervalMinutes Interval between syncs (minimum 15 on Android/WorkManager)
     */
    fun schedulePeriodicSync(intervalMinutes: Int = DEFAULT_SYNC_INTERVAL_MINUTES)

    /**
     * Cancel any scheduled periodic sync.
     */
    fun cancelPeriodicSync()

    /**
     * Request an immediate one-time sync. Does nothing while an earlier request is still to finish.
     */
    fun requestImmediateSync()
}

/** Default sync interval: 15 minutes (WorkManager minimum on Android). */
const val DEFAULT_SYNC_INTERVAL_MINUTES = 15
