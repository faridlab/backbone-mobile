package id.startapp.presentation.root

import app.cash.sqldelight.db.SqlDriver
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.destroy
import com.arkivanov.essenty.lifecycle.resume
import id.startapp.application.usecases.auth.RegisterUseCase
import id.startapp.domain.auth.entity.AuthToken
import id.startapp.infrastructure.events.AppEvent
import id.startapp.infrastructure.events.AppEventBus
import id.startapp.infrastructure.sync.LocalUserData
import id.startapp.domain.notification.NotificationInbox
import id.startapp.infrastructure.database.DatabaseManager
import id.startapp.infrastructure.di.appModules
import id.startapp.presentation.navigation.AppNavigator
import id.startapp.presentation.navigation.PendingAction
import id.startapp.infrastructure.repository.FakeKeyValueStorage
import id.startapp.infrastructure.repository.FakeTokenStorage
import id.startapp.infrastructure.storage.KeyValueStorage
import id.startapp.infrastructure.storage.TokenStorage
import id.startapp.infrastructure.sync.createInMemoryDriver
import id.startapp.infrastructure.sync.createOnlineConnectivityMonitor
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.home.ScreenOpener
import id.startapp.presentation.shell.Access
import id.startapp.presentation.shell.AppShell
import id.startapp.presentation.shell.AppTab
import id.startapp.presentation.shell.Brand
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.Module
import org.koin.dsl.module
import org.koin.mp.KoinPlatform
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFails
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

private object NoNavigator : AppNavigator {
    override fun cover(screen: String, id: String) = Unit
    override fun closeCover() = Unit
    override fun selectTab(id: String) = Unit
    override val isSignedIn = MutableStateFlow(true)
    override fun signIn() = Unit
    override fun withSession(pending: PendingAction) = Unit
}

/** The app's real Koin modules can build the root and its sign-in screen. */
@OptIn(ExperimentalCoroutinesApi::class)
class CreateRootComponentTest {

    private lateinit var platform: Module

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        DatabaseManager.close()
        // Only what a platform module provides is stood in for.
        platform = module {
            single<SqlDriver> { createInMemoryDriver().also { DatabaseManager.initDriver(it) } }
            single<TokenStorage> { FakeTokenStorage() }
            single<KeyValueStorage> { FakeKeyValueStorage() }
            single { createOnlineConnectivityMonitor() }
        }
        startKoin {
            modules(appModules(platform, module {}))
        }
    }

    @AfterTest
    fun tearDown() {
        stopKoin()
        DatabaseManager.close()
        // Kept rather than reset: a screen's background read may still finish, and finding no main
        // dispatcher would fail whichever test runs next.
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @Test
    fun `without a session the root opens a working Login`() {
        val lifecycle = LifecycleRegistry()
        val root = createRootComponent(DefaultComponentContext(lifecycle))
        lifecycle.resume()

        assertIs<RootComponent.Child.Auth>(root.stack.value.active.instance)
        lifecycle.destroy()
    }

    @Test
    fun `a product that lets guests in shows the tabs without a session`() {
        stopKoin()
        val product = module { single { AppShell(access = Access.Guest) } }
        startKoin { modules(appModules(platform, product)) }

        val lifecycle = LifecycleRegistry()
        val root = createRootComponent(DefaultComponentContext(lifecycle))
        lifecycle.resume()

        assertIs<RootComponent.Child.Main>(root.stack.value.active.instance)
        lifecycle.destroy()
    }

    @Test
    fun `an ended guest session deletes the cached pictures and tells the product`() = runTest {
        stopKoin()
        val picturesCleared = CompletableDeferred<Unit>()
        var ended = 0
        val product = module {
            single { AppShell(access = Access.Guest, onSessionEnded = { ended++ }) }
            // The real one, except that clearing pictures is only counted.
            single {
                LocalUserData(get(), get(), get(), get(), clearImages = { picturesCleared.complete(Unit) })
            }
        }
        startKoin { modules(appModules(platform, product)) }
        val tokens = KoinPlatform.getKoin().get<TokenStorage>()
        tokens.storeToken(AuthToken(accessToken = "access", refreshToken = "refresh", expiresIn = 3600))
        val lifecycle = LifecycleRegistry()
        val root = createRootComponent(DefaultComponentContext(lifecycle))
        lifecycle.resume()
        // Deleting runs on another thread, so the test waits for the tabs that are built after it.
        val rebuilt = CompletableDeferred<Unit>()
        root.stack.subscribe {
            val shown = it.active.configuration
            if (shown is RootComponent.Config.Main && shown.visit > 0) rebuilt.complete(Unit)
        }

        tokens.clearToken()
        KoinPlatform.getKoin().get<AppEventBus>().emit(AppEvent.SessionExpired)

        rebuilt.await()
        assertTrue(picturesCleared.isCompleted)
        assertEquals(1, ended)
        lifecycle.destroy()
    }

    @Test
    fun `Home offers the registered resources and can open one`() {
        val resources = KoinPlatform.getKoin().get<HomeResources>()
        assertEquals(listOf("todo"), resources.entries.map { it.id })

        val lifecycle = LifecycleRegistry()
        assertNotNull(resources.opener).open(DefaultComponentContext(lifecycle), "todo", { null }, onClose = {}, navigator = NoNavigator)
        lifecycle.destroy()
    }

    @Test
    fun `use cases with a default rate limiter can be built`() {
        assertNotNull(KoinPlatform.getKoin().get<RegisterUseCase>())
    }

    @Test
    fun `a product's module replaces the skeleton's layout`() {
        assertTrue(KoinPlatform.getKoin().get<AppShell>().tabs.isEmpty())
        stopKoin()
        val product = module {
            single { AppShell(brand = Brand(name = "Sample")) }
        }
        startKoin { modules(appModules(platform, product)) }

        val lifecycle = LifecycleRegistry()
        val root = createRootComponent(DefaultComponentContext(lifecycle))

        assertEquals("Sample", root.brand.name)
        lifecycle.destroy()
    }

    @Test
    fun `the inbox a product switches on can be built`() {
        assertNotNull(KoinPlatform.getKoin().get<NotificationInbox>())
    }

    @Test
    fun `a layout that cannot be shown stops the app at startup`() {
        stopKoin()
        val tab = AppTab("a", "A", Icons.Default.Home, ScreenOpener { _, _, _, _, _ -> error("not opened") })
        val product = module {
            single { AppShell(tabs = listOf(tab, tab, tab)) }
        }
        startKoin { modules(appModules(platform, product)) }

        assertFails { createRootComponent(DefaultComponentContext(LifecycleRegistry())) }
    }
}
