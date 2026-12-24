package id.startapp.presentation.root

import app.cash.sqldelight.db.SqlDriver
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.destroy
import com.arkivanov.essenty.lifecycle.resume
import id.startapp.application.usecases.auth.RegisterUseCase
import id.startapp.infrastructure.database.DatabaseManager
import id.startapp.infrastructure.di.databaseModule
import id.startapp.infrastructure.di.networkModule
import id.startapp.infrastructure.di.presentationModule
import id.startapp.infrastructure.di.repositoryModule
import id.startapp.infrastructure.di.useCaseModule
import id.startapp.infrastructure.repository.FakeKeyValueStorage
import id.startapp.infrastructure.repository.FakeTokenStorage
import id.startapp.infrastructure.storage.KeyValueStorage
import id.startapp.infrastructure.storage.TokenStorage
import id.startapp.infrastructure.sync.createInMemoryDriver
import id.startapp.infrastructure.sync.createOnlineConnectivityMonitor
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
            modules(platform, databaseModule, networkModule, repositoryModule, useCaseModule, presentationModule)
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
    fun `use cases with a default rate limiter can be built`() {
        assertNotNull(KoinPlatform.getKoin().get<RegisterUseCase>())
    }
}
