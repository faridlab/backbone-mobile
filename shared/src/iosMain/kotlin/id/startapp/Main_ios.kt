@file:OptIn(ExperimentalDecomposeApi::class)

package id.startapp

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import app.cash.sqldelight.db.SqlDriver
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.decompose.ExperimentalDecomposeApi
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.PredictiveBackGestureOverlay
import com.arkivanov.essenty.backhandler.BackDispatcher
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
import id.startapp.presentation.root.App
import id.startapp.presentation.root.createRootComponent
import id.startapp.presentation.util.SafariBrowser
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
    // iOS has no back button, so the swipe from the leading edge is what feeds this dispatcher.
    val back = BackDispatcher()
    val root = createRootComponent(
        DefaultComponentContext(lifecycle = ApplicationLifecycle(), backHandler = back),
    )

    return ComposeUIViewController {
        PredictiveBackGestureOverlay(
            backDispatcher = back,
            // The screens move with the finger, which shows the gesture without an icon.
            backIcon = null,
            modifier = Modifier.fillMaxSize(),
            endEdgeEnabled = false,
        ) {
            App(root)
        }
    }
}

/** Called when a page in the browser tab opens the app's return address. */
fun closeInAppBrowser() = SafariBrowser.close()

/**
 * Helper to access UserDefaults on iOS.
 */
fun iosUserDefaults(): platform.Foundation.NSUserDefaults {
    return platform.Foundation.NSUserDefaults.standardUserDefaults
}
