package id.startapp.presentation.root

import app.cash.sqldelight.db.SqlDriver
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.destroy
import com.arkivanov.essenty.lifecycle.resume
import id.startapp.application.usecases.auth.RegisterUseCase
import id.startapp.infrastructure.database.DatabaseManager
import id.startapp.infrastructure.di.sharedModules
import id.startapp.infrastructure.repository.FakeKeyValueStorage
import id.startapp.infrastructure.repository.FakeTokenStorage
import id.startapp.infrastructure.storage.KeyValueStorage
import id.startapp.infrastructure.storage.TokenStorage
import id.startapp.infrastructure.sync.createInMemoryDriver
import id.startapp.infrastructure.sync.createOnlineConnectivityMonitor
import id.startapp.presentation.screens.home.HomeResources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.mp.KoinPlatform
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** The app's real Koin modules can build the root and its Login screen. */
@OptIn(ExperimentalCoroutinesApi::class)
class CreateRootComponentTest {

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        DatabaseManager.close()
        // Only what a platform module provides is stood in for.
        val platform = module {
            single<SqlDriver> { createInMemoryDriver().also { DatabaseManager.initDriver(it) } }
            single<TokenStorage> { FakeTokenStorage() }
            single<KeyValueStorage> { FakeKeyValueStorage() }
            single { createOnlineConnectivityMonitor() }
        }
        startKoin {
            modules(sharedModules + platform)
        }
    }

    @AfterTest
    fun tearDown() {
        stopKoin()
        DatabaseManager.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `without a session the root opens a working Login`() {
        val lifecycle = LifecycleRegistry()
        val root = createRootComponent(DefaultComponentContext(lifecycle))
        lifecycle.resume()

        assertIs<RootComponent.Child.Login>(root.stack.value.active.instance)
        lifecycle.destroy()
    }

    @Test
    fun `Home offers the registered resources and can open one`() {
        val resources = KoinPlatform.getKoin().get<HomeResources>()
        assertEquals(listOf("todo"), resources.entries.map { it.id })

        val lifecycle = LifecycleRegistry()
        assertNotNull(resources.opener).open(DefaultComponentContext(lifecycle), "todo", { null }, onClose = {})
        lifecycle.destroy()
    }

    @Test
    fun `use cases with a default rate limiter can be built`() {
        assertNotNull(KoinPlatform.getKoin().get<RegisterUseCase>())
    }
}
