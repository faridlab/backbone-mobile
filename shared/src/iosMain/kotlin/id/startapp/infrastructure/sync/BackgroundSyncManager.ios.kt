package id.startapp.infrastructure.sync

import id.startapp.core.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform
import kotlin.time.Duration.Companion.minutes

/**
 * iOS implementation of BackgroundSyncManager.
 *
 * Syncs inside the running app. Syncing while the app is suspended needs a BGAppRefreshTask, which
 * is not set up: its identifier goes in Info.plist and it is registered in the AppDelegate.
 *
 * Call it from the main thread. Dependency injection must have started before the first sync runs.
 */
actual object BackgroundSyncManager {

    private val logger = AppLogger.withTag("BackgroundSyncManager")

    // Not tied to a screen: leaving one must not cut off a change that is being sent.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var periodic: Job? = null
    private var immediate: Job? = null

    private var _isInitialized: Boolean = false
    actual val isInitialized: Boolean get() = _isInitialized

    actual val isSyncScheduled: Boolean get() = periodic?.isActive == true

    actual fun init(isDebug: Boolean) {
        _isInitialized = true
    }

    actual fun schedulePeriodicSync(intervalMinutes: Int) {
        if (!isInitialized || isSyncScheduled) return
        periodic = scope.launch {
            while (isActive) {
                delay(intervalMinutes.minutes)
                sync("auto")
            }
        }
    }

    actual fun cancelPeriodicSync() {
        periodic?.cancel()
        periodic = null
    }

    actual fun requestImmediateSync() {
        if (!isInitialized || immediate?.isActive == true) return
        immediate = scope.launch { sync("on_connect") }
    }

    @Suppress("TooGenericExceptionCaught") // An exception that escaped here would end the app.
    private suspend fun sync(triggerType: String) {
        try {
            KoinPlatform.getKoin().get<SyncWorker>().performSync(triggerType)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Sync failed" }
        }
    }
}
