package id.startapp.presentation.root

import app.cash.sqldelight.db.SqlDriver
import com.arkivanov.decompose.ComponentContext
import id.startapp.application.usecases.auth.LogoutUseCase
import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.infrastructure.database.dao.ConflictDao
import id.startapp.infrastructure.database.dao.SyncHistoryDao
import id.startapp.infrastructure.events.AppEventBus
import id.startapp.infrastructure.network.ConnectivityMonitor
import id.startapp.infrastructure.network.BuildConfig
import id.startapp.infrastructure.network.ConnectivityStatus
import id.startapp.infrastructure.network.api.TwoFactorApiClient
import id.startapp.infrastructure.sync.BackgroundSyncManager
import id.startapp.infrastructure.sync.OutboxManager
import id.startapp.infrastructure.sync.SyncStateHolder
import id.startapp.presentation.screens.account.AccountDependencies
import id.startapp.presentation.screens.account.AccountViewModel
import id.startapp.presentation.screens.account.ChangePasswordViewModel
import id.startapp.presentation.screens.account.SyncViewModel
import id.startapp.presentation.screens.account.TwoFactorViewModel
import id.startapp.presentation.screens.auth.authDependencies
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.inbox.InboxViewModel
import id.startapp.presentation.screens.main.MainDependencies
import id.startapp.presentation.screens.main.MainViewModel
import id.startapp.presentation.screens.onboarding.Onboarding
import id.startapp.presentation.shell.Access
import id.startapp.presentation.shell.AppShell
import kotlinx.coroutines.flow.map
import org.koin.core.Koin
import org.koin.core.qualifier.named
import org.koin.mp.KoinPlatform

/**
 * Builds the app's root from the started Koin graph. Each platform calls this once per window,
 * on the main thread.
 */
fun createRootComponent(componentContext: ComponentContext): RootComponent {
    val koin = KoinPlatform.getKoin()
    // Creating the driver is what opens the database the offline data lives in.
    koin.get<SqlDriver>()
    // Built here, so that a shell that cannot be shown stops the app at startup.
    val shell = koin.get<AppShell>()
    val authRepository = koin.get<AuthRepository>()
    return RootComponent(
        componentContext = componentContext,
        words = koin.get(),
        appearance = koin.get(),
        brand = shell.brand,
        dependencies = RootDependencies(
            isSignedIn = authRepository::isAuthenticated,
            appEvents = koin.get<AppEventBus>().events,
            onboarding = Onboarding(shell.onboarding, koin.get()),
            auth = authDependencies(koin),
            main = mainDependencies(koin, shell),
            isOnline = koin.get<ConnectivityMonitor>().status.map { it != ConnectivityStatus.OFFLINE },
            requestSync = BackgroundSyncManager::requestImmediateSync,
            guest = guestAccess(koin, shell),
            onSessionEnded = shell.onSessionEnded,
        ),
    )
}

private fun guestAccess(koin: Koin, shell: AppShell): GuestAccess? {
    if (shell.access != Access.Guest) return null
    val logout = koin.get<LogoutUseCase>()
    return GuestAccess(clearUserData = { logout() }, storage = koin.get())
}

private fun mainDependencies(koin: Koin, shell: AppShell): MainDependencies {
    val resources = koin.get<HomeResources>()
    val syncState = koin.get<SyncStateHolder>()
    return MainDependencies(
        home = resources,
        tabs = shell.tabs,
        homeScreen = shell.home,
        covers = shell.covers,
        auth = authDependencies(koin),
        onPendingAction = shell.onPendingAction,
        inboxViewModel = if (shell.inbox) {
            { InboxViewModel(koin.get()) }
        } else {
            null
        },
        viewModel = {
            MainViewModel(
                resources.entries,
                shell.tabs,
                koin.get(),
                allSettings = shell.account.settings,
                loadsAtStart = shell.access == Access.SignInFirst,
            )
        },
        accountViewModel = {
            AccountViewModel(
                logout = koin.get(),
                pendingChanges = {
                    syncState.refreshCounts()
                    syncState.state.value.unsavedCount
                },
            )
        },
        account = accountDependencies(koin, shell),
    )
}

private fun accountDependencies(koin: Koin, shell: AppShell) = AccountDependencies(
    shell = shell,
    words = koin.get(),
    appearance = koin.get(),
    syncViewModel = {
        SyncViewModel(
            outbox = koin.get<OutboxManager>(),
            conflicts = koin.get<ConflictDao>(),
            history = koin.get<SyncHistoryDao>(),
            syncState = koin.get<SyncStateHolder>().state,
            events = koin.get<AppEventBus>().events,
            requestSync = BackgroundSyncManager::requestImmediateSync,
        )
    },
    changePasswordViewModel = { ChangePasswordViewModel(koin.get()) },
    twoFactorViewModel = shell.account.twoFactorPath?.let { path ->
        {
            val baseUrl = "${BuildConfig.API_BASE_URL}/${path.trim('/')}"
            TwoFactorViewModel(TwoFactorApiClient(koin.get(named("authenticated")), baseUrl))
        }
    },
    version = BuildConfig.VERSION_NAME,
)
