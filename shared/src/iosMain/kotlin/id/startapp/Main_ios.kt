package id.startapp

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import app.cash.sqldelight.db.SqlDriver
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.ApplicationLifecycle
import id.startapp.infrastructure.di.initKoin
import id.startapp.infrastructure.monitoring.Analytics
import id.startapp.infrastructure.monitoring.CrashReporter
import id.startapp.infrastructure.monitoring.PerformanceMonitor
import id.startapp.infrastructure.network.BuildConfig
import id.startapp.infrastructure.network.ConnectivityMonitor
import id.startapp.infrastructure.network.HttpClientFactory
import id.startapp.infrastructure.push.PushNotificationManager
import id.startapp.infrastructure.sync.BackgroundSyncManager
import id.startapp.infrastructure.sync.OutboxManager
import id.startapp.presentation.ui.theme.AppTheme
import kotlinx.coroutines.runBlocking
import org.koin.mp.KoinPlatform
import platform.UIKit.UIDevice
import platform.UIKit.UIViewController

/**
 * Initialize Koin for iOS.
 *
 * @param sentryDsn Sentry DSN passed from Swift AppDelegate (optional)
 */
fun initKoinIOS(sentryDsn: String = "") {
    // Initialize observability (crash reporting, analytics, performance monitoring)
    CrashReporter.init(dsn = sentryDsn, isDebug = BuildConfig.IS_DEBUG)
    Analytics.init(isDebug = BuildConfig.IS_DEBUG)
    PerformanceMonitor.init(isDebug = BuildConfig.IS_DEBUG)
    PushNotificationManager.init(isDebug = BuildConfig.IS_DEBUG)
    BackgroundSyncManager.init(isDebug = BuildConfig.IS_DEBUG)
    BackgroundSyncManager.schedulePeriodicSync()

    // initKoin already registers platformModule.
    initKoin()
    startServices()
}

/** The same start-up work the Android application does once dependency injection is ready. */
private fun startServices() {
    val koin = KoinPlatform.getKoin()
    // Creating the driver is what hands it to DatabaseManager, which the DAOs read.
    koin.get<SqlDriver>()
    koin.get<ConnectivityMonitor>().startMonitoring()

    val deviceId = runBlocking { koin.get<OutboxManager>().getDeviceId() }
    HttpClientFactory.setDeviceIdentity(deviceId, UIDevice.currentDevice.model)
}

/**
 * The view controller that hosts the Compose UI. Call [initKoinIOS] first.
 */
fun MainViewController(): UIViewController {
    // Created outside the composition, so recomposition keeps the same navigation state.
    // It follows the application's foreground and background transitions.
    @Suppress("UnusedPrivateProperty") // Handed to the root component once there is one.
    val componentContext = DefaultComponentContext(lifecycle = ApplicationLifecycle())

    return ComposeUIViewController { PlaceholderScreen() }
}

@Composable
private fun PlaceholderScreen() {
    AppTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Backbone",
                    style = MaterialTheme.typography.headlineLarge,
                )
            }
        }
    }
}

/**
 * Helper to access UserDefaults on iOS.
 */
fun iosUserDefaults(): platform.Foundation.NSUserDefaults {
    return platform.Foundation.NSUserDefaults.standardUserDefaults
}
