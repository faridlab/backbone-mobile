package id.startapp.presentation.root

import androidx.compose.runtime.Composable
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.resume
import com.arkivanov.essenty.lifecycle.stop
import id.startapp.application.usecases.auth.CompleteMfaLoginUseCase
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.application.usecases.auth.GetCurrentUserUseCase
import id.startapp.application.usecases.auth.LoginUseCase
import id.startapp.application.usecases.auth.LogoutUseCase
import id.startapp.infrastructure.events.AppEvent
import id.startapp.infrastructure.events.AppEventBus
import id.startapp.infrastructure.repository.FakeKeyValueStorage
import id.startapp.presentation.screens.home.HomeEntry
import id.startapp.presentation.screens.home.HomeIntent
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.home.HomeViewModel
import id.startapp.presentation.screens.home.ResourceContent
import id.startapp.presentation.screens.home.ResourceOpener
import id.startapp.presentation.screens.login.LoginIntent
import id.startapp.presentation.screens.login.LoginViewModel
import id.startapp.presentation.words.Phrase
import id.startapp.presentation.words.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class RootComponentTest {

    private val repository = FakeAuthRepository()
    private val events = AppEventBus()
    private val opened = mutableListOf<String>()
    private var close: () -> Unit = {}

    private val resources = HomeResources(
        entries = listOf(HomeEntry("todos", "Todos", "todo:read")),
        opener = ResourceOpener { _, resourceId, _, onClose ->
            opened += resourceId
            close = onClose
            object : ResourceContent {
                @Composable
                override fun Content() = Unit
            }
        },
    )

    private val online = MutableStateFlow(true)
    private val lifecycle = LifecycleRegistry()
    private var syncRequests = 0

    private fun root(signedIn: Boolean): RootComponent {
        val root = RootComponent(
            componentContext = DefaultComponentContext(lifecycle),
            dependencies = RootDependencies(
                isSignedIn = { signedIn },
                appEvents = events.events,
                loginViewModel = { message ->
                    LoginViewModel(
                        LoginUseCase(repository),
                        CompleteMfaLoginUseCase(repository),
                        message,
                        Dispatchers.Unconfined,
                    )
                },
                homeViewModel = {
                    HomeViewModel(
                        resources.entries,
                        GetCurrentUserUseCase(repository),
                        LogoutUseCase(repository),
                        { 0 },
                        Dispatchers.Unconfined,
                    )
                },
                homeResources = resources,
                isOnline = online,
                requestSync = { syncRequests++ },
            ),
            words = Words(FakeKeyValueStorage()),
            context = Dispatchers.Unconfined,
        )
        lifecycle.resume()
        return root
    }

    private val RootComponent.child get() = stack.value.active.instance

    @Test
    fun `a stored session opens Home`() {
        assertIs<RootComponent.Child.Home>(root(signedIn = true).child)
    }

    @Test
    fun `opening the app and returning to it each ask for a sync`() {
        root(signedIn = true)
        assertEquals(1, syncRequests)

        lifecycle.stop()
        assertEquals(1, syncRequests)
        lifecycle.resume()
        assertEquals(2, syncRequests)
    }

    @Test
    fun `a sync is asked for once the connection is back and the app is in front`() {
        online.value = false
        root(signedIn = true)
        assertEquals(0, syncRequests)

        online.value = true
        assertEquals(1, syncRequests)

        lifecycle.stop()
        online.value = false
        online.value = true
        assertEquals(1, syncRequests)
    }

    @Test
    fun `no session opens Login`() {
        val login = assertIs<RootComponent.Child.Login>(root(signedIn = false).child)

        assertNull(login.viewModel.currentState.message)
    }

    @Test
    fun `signing in opens Home`() {
        val root = root(signedIn = false)
        val viewModel = assertIs<RootComponent.Child.Login>(root.child).viewModel
        assertEquals(0, syncRequests)

        viewModel.onIntent(LoginIntent.EmailChanged("me@example.com"))
        viewModel.onIntent(LoginIntent.PasswordChanged("secret"))
        viewModel.onIntent(LoginIntent.Submit)

        assertIs<RootComponent.Child.Home>(root.child)
        assertEquals(1, syncRequests)
    }

    @Test
    fun `an expired session returns to Login and says why`() {
        val root = root(signedIn = true)

        events.tryEmit(AppEvent.SessionExpired)

        val login = assertIs<RootComponent.Child.Login>(root.child)
        assertEquals(Phrase("session.expired"), login.viewModel.currentState.message)
    }

    @Test
    fun `signing out returns to Login`() {
        val root = root(signedIn = true)

        assertIs<RootComponent.Child.Home>(root.child).component.viewModel.onIntent(HomeIntent.SignOut)

        assertIs<RootComponent.Child.Login>(root.child)
    }

    @Test
    fun `a resource opens in the slot and closes again`() {
        val home = assertIs<RootComponent.Child.Home>(root(signedIn = true).child).component

        home.open("todos")
        assertEquals(listOf("todos"), opened)
        assertEquals("todos", home.openResource.value.child?.configuration)

        close()
        assertNull(home.openResource.value.child)
    }
}
