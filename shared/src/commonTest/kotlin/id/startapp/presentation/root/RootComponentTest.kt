package id.startapp.presentation.root

import id.startapp.application.usecases.auth.EnrolAtSignInUseCase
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
import id.startapp.presentation.screens.account.AccountIntent
import id.startapp.presentation.screens.account.AccountViewModel
import id.startapp.presentation.screens.account.accountDependencies
import id.startapp.presentation.appearance.Appearance
import id.startapp.presentation.appearance.ThemeMode
import id.startapp.presentation.screens.auth.AuthComponent
import id.startapp.presentation.screens.auth.AuthDependencies
import id.startapp.presentation.shell.AuthOptions
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.main.MainComponent
import id.startapp.presentation.screens.main.MainDependencies
import id.startapp.presentation.screens.main.MainViewModel
import id.startapp.presentation.screens.onboarding.Onboarding
import id.startapp.presentation.shell.OnboardingPage
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.screens.home.ScreenOpener
import id.startapp.presentation.screens.login.LoginIntent
import id.startapp.presentation.screens.login.LoginViewModel
import id.startapp.presentation.words.Phrase
import id.startapp.presentation.words.Words
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val PAGES = listOf(OnboardingPage("Welcome", "Hello"))

class RootComponentTest {

    private val repository = FakeAuthRepository()
    private val events = AppEventBus()
    private val opened = mutableListOf<String>()
    private var close: () -> Unit = {}

    private val resources = HomeResources(
        entries = listOf(HomeEntry("todos", "Todos", "todo:read")),
        opener = ScreenOpener { _, resourceId, _, onClose, _ ->
            opened += resourceId
            close = onClose
            object : ScreenContent {
                @Composable
                override fun Content() = Unit
            }
        },
    )

    private val online = MutableStateFlow(true)
    private val lifecycle = LifecycleRegistry()
    private var syncRequests = 0
    private var endedSessions = 0

    private val storage = FakeKeyValueStorage()

    private val appearance = Appearance(storage)

    private fun root(signedIn: Boolean, pages: List<OnboardingPage> = emptyList()): RootComponent {
        val root = RootComponent(
            componentContext = DefaultComponentContext(lifecycle),
            dependencies = RootDependencies(
                isSignedIn = { signedIn },
                appEvents = events.events,
                onboarding = Onboarding(pages, storage),
                auth = authDependenciesOf { message ->
                    LoginViewModel(
                        LoginUseCase(repository),
                        CompleteMfaLoginUseCase(repository),
                        EnrolAtSignInUseCase(repository),
                        message,
                        Dispatchers.Unconfined,
                    )
                },
                main = MainDependencies(
                    home = resources,
                    tabs = emptyList(),
                    viewModel = {
                        MainViewModel(
                            resources.entries,
                            emptyList(),
                            GetCurrentUserUseCase(repository),
                            Dispatchers.Unconfined,
                        )
                    },
                    accountViewModel = {
                        AccountViewModel(LogoutUseCase(repository), { 0 }, Dispatchers.Unconfined)
                    },
                    account = accountDependencies(appearance = appearance),
                ),
                isOnline = online,
                requestSync = { syncRequests++ },
                onSessionEnded = { endedSessions++ },
            ),
            words = Words(FakeKeyValueStorage()),
            appearance = appearance,
            context = Dispatchers.Unconfined,
        )
        lifecycle.resume()
        return root
    }

    private val RootComponent.child get() = stack.value.active.instance

    private val RootComponent.login
        get() = assertIs<AuthComponent.Child.Login>(
            assertIs<RootComponent.Child.Auth>(child).component.stack.value.active.instance,
        ).viewModel

    private val RootComponent.main get() = assertIs<RootComponent.Child.Main>(child).component

    private val RootComponent.onboarding get() = assertIs<RootComponent.Child.Onboarding>(child).component

    private fun RootComponent.signIn() {
        login.onIntent(LoginIntent.EmailChanged("me@example.com"))
        login.onIntent(LoginIntent.PasswordChanged("secret"))
        login.onIntent(LoginIntent.Submit)
    }

    private fun RootComponent.signOut() {
        main.select(MainComponent.Config.Account)
        assertIs<MainComponent.Child.Account>(main.stack.value.active.instance)
            .component.viewModel.run {
                onIntent(AccountIntent.SignOut)
                onIntent(AccountIntent.ConfirmSignOut)
            }
    }

    @Test
    fun `the saved appearance is read before the first screen`() = runTest {
        storage.putString("appearance", "dark")

        root(signedIn = true)

        assertEquals(ThemeMode.Dark, appearance.choice.value)
    }

    @Test
    fun `a stored session opens Home`() {
        val main = root(signedIn = true).main

        assertIs<MainComponent.Child.Home>(main.stack.value.active.instance)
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
        assertNull(root(signedIn = false).login.currentState.message)
    }

    @Test
    fun `signing in opens Home`() {
        val root = root(signedIn = false)
        assertEquals(0, syncRequests)

        root.signIn()

        assertIs<MainComponent.Child.Home>(root.main.stack.value.active.instance)
        assertEquals(1, syncRequests)
    }

    @Test
    fun `an expired session returns to Login and says why`() {
        val root = root(signedIn = true)

        events.tryEmit(AppEvent.SessionExpired)

        assertEquals(Phrase("session.expired"), root.login.currentState.message)
        assertEquals(1, endedSessions)
    }

    @Test
    fun `signing out from Account returns to Login`() {
        val root = root(signedIn = true)

        root.signOut()

        assertNull(root.login.currentState.message)
        assertEquals(1, endedSessions)
    }

    @Test
    fun `Login says when signing out left data on the device`() {
        repository.logoutResult = Result.Error(NetworkError.DatabaseError())
        val root = root(signedIn = true)

        root.signOut()

        assertEquals(Phrase("account.sign_out_incomplete"), root.login.currentState.message)
    }

    @Test
    fun `intro pages show first on a device that has not seen them`() = runTest {
        val root = root(signedIn = false, pages = PAGES)
        assertEquals(PAGES, root.onboarding.pages)

        root.onboarding.finish()

        assertNull(root.login.currentState.message)
        assertTrue(storage.getBoolean("onboarding_seen") == true)
    }

    @Test
    fun `seen intro pages are not shown again`() = runTest {
        storage.putBoolean("onboarding_seen", true)

        assertIs<RootComponent.Child.Auth>(root(signedIn = false, pages = PAGES).child)
    }

    @Test
    fun `someone already signed in is never shown the intro pages`() = runTest {
        assertIs<RootComponent.Child.Main>(root(signedIn = true, pages = PAGES).child)

        assertIs<RootComponent.Child.Auth>(root(signedIn = false, pages = PAGES).child)
    }

    @Test
    fun `finished intro pages stay away the next time the app starts`() = runTest {
        root(signedIn = false, pages = PAGES).onboarding.finish()

        assertIs<RootComponent.Child.Auth>(root(signedIn = false, pages = PAGES).child)
    }

    @Test
    fun `a resource opens in the slot and closes again`() {
        val home = assertIs<MainComponent.Child.Home>(root(signedIn = true).main.stack.value.active.instance)
            .component

        home.open("todos")
        assertEquals(listOf("todos"), opened)
        assertEquals("todos", home.openResource.value.child?.configuration)

        close()
        assertNull(home.openResource.value.child)
    }
}

private fun authDependenciesOf(loginViewModel: (message: String?) -> LoginViewModel) =
    AuthDependencies(AuthOptions(), loginViewModel) { _, _, _ -> error("No test here opens a form") }
