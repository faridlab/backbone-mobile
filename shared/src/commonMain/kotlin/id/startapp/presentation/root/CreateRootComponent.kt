package id.startapp.presentation.root

import app.cash.sqldelight.db.SqlDriver
import com.arkivanov.decompose.ComponentContext
import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.infrastructure.events.AppEventBus
import id.startapp.infrastructure.network.ConnectivityMonitor
import id.startapp.infrastructure.network.ConnectivityStatus
import id.startapp.infrastructure.sync.BackgroundSyncManager
import id.startapp.infrastructure.sync.SyncStateHolder
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.home.HomeViewModel
import id.startapp.presentation.screens.login.LoginViewModel
import kotlinx.coroutines.flow.map
import org.koin.mp.KoinPlatform

/**
 * Builds the app's root from the started Koin graph. Each platform calls this once per window,
 * on the main thread.
 */
fun createRootComponent(componentContext: ComponentContext): RootComponent {
    val koin = KoinPlatform.getKoin()
    // Creating the driver is what opens the database the offline data lives in.
    koin.get<SqlDriver>()
    val syncState = koin.get<SyncStateHolder>()
    val resources = koin.get<HomeResources>()
    val authRepository = koin.get<AuthRepository>()
    return RootComponent(
        componentContext = componentContext,
        words = koin.get(),
        dependencies = RootDependencies(
            isSignedIn = authRepository::isAuthenticated,
            appEvents = koin.get<AppEventBus>().events,
            loginViewModel = { message -> LoginViewModel(koin.get(), koin.get(), message) },
            homeViewModel = {
                HomeViewModel(
                    allEntries = resources.entries,
                    getCurrentUser = koin.get(),
                    logout = koin.get(),
                    pendingChanges = {
                        syncState.refreshCounts()
                        syncState.state.value.pendingCount
                    },
                )
            },
            homeResources = resources,
            isOnline = koin.get<ConnectivityMonitor>().status.map { it != ConnectivityStatus.OFFLINE },
            requestSync = BackgroundSyncManager::requestImmediateSync,
        ),
    )
}
