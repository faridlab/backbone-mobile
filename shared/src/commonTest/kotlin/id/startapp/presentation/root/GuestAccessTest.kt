package id.startapp.presentation.root

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.runtime.Composable
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.instancekeeper.InstanceKeeperDispatcher
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.resume
import com.arkivanov.essenty.statekeeper.SerializableContainer
import com.arkivanov.essenty.statekeeper.StateKeeperDispatcher
import id.startapp.application.usecases.auth.CompleteMfaLoginUseCase
import id.startapp.application.usecases.auth.EnrolAtSignInUseCase
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.application.usecases.auth.GetCurrentUserUseCase
import id.startapp.application.usecases.auth.LoginUseCase
import id.startapp.application.usecases.auth.LogoutUseCase
import id.startapp.domain.auth.entity.User
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.events.AppEvent
import id.startapp.infrastructure.events.AppEventBus
import id.startapp.infrastructure.repository.FakeKeyValueStorage
import id.startapp.presentation.appearance.Appearance
import id.startapp.presentation.navigation.AppNavigator
import id.startapp.presentation.navigation.PendingAction
import id.startapp.presentation.navigation.TabIds
import id.startapp.presentation.screens.account.AccountIntent
import id.startapp.presentation.screens.account.AccountViewModel
import id.startapp.presentation.screens.account.accountDependencies
import id.startapp.presentation.screens.auth.AuthDependencies
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.screens.home.ScreenOpener
import id.startapp.presentation.screens.inbox.FakeNotificationInbox
import id.startapp.presentation.screens.inbox.InboxViewModel
import id.startapp.presentation.screens.inbox.notifications
import id.startapp.presentation.screens.login.LoginIntent
import id.startapp.presentation.screens.auth.AuthComponent
import id.startapp.presentation.screens.login.LoginViewModel
import id.startapp.presentation.screens.main.MainComponent
import id.startapp.presentation.screens.main.MainDependencies
import id.startapp.presentation.screens.main.MainViewModel
import id.startapp.presentation.screens.onboarding.Onboarding
import id.startapp.presentation.shell.AppShell
import id.startapp.presentation.shell.AppTab
import id.startapp.presentation.shell.AuthOptions
import id.startapp.presentation.shell.OnboardingPage
import id.startapp.presentation.shell.SettingsItem
import id.startapp.presentation.shell.SettingsSection
import id.startapp.presentation.words.Words
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import id.startapp.presentation.screens.auth.SignInOpener
import id.startapp.presentation.screens.auth.SignInRequest
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

private val SAVE_ITEM = PendingAction("save", mapOf("id" to "a"))
private val DETAIL = MainComponent.Cover.Screen("detail", "a")
private val MEMBERS = MainComponent.Config.Product("members")

/** Stands for a screen of a product's, and keeps the navigator it was given. */
private class Screen(val id: String, val navigator: AppNavigator) : ScreenContent {
    @Composable
    override fun Content() = Unit
}

private val SCREEN = ScreenOpener { _: ComponentContext, id, _, _, navigator -> Screen(id, navigator) }

class GuestAccessTest {

    private var hasSession = false
    private val repository = FakeAuthRepository()
    private val events = AppEventBus()
    private val storage = FakeKeyValueStorage()
    private var syncRequests = 0
    private val ran = mutableListOf<PendingAction>()
    /** What held each time the product was told to forget the person. */
    private val ended = mutableListOf<String>()
    private var endState: () -> String = { "" }
    private val inbox = FakeNotificationInbox(notifications(2))

    private val items = listOf(
        SettingsItem("help", "Help", SCREEN, showToGuest = true),
        SettingsItem("addresses", "Addresses", SCREEN),
    )

    private val shell = AppShell(
        tabs = listOf(AppTab("members", "Members", Icons.Default.Home, SCREEN, permission = "item:read")),
        covers = mapOf("detail" to SCREEN),
    )

    init {
        repository.getCurrentUserResult = Result.Success(
            User(id = "1", username = "me", email = "me@example.com", permissions = listOf("*")),
        )
    }

    /** One run of the app; [saved] is what the platform kept from the run before. */
    private inner class Host(
        saved: SerializableContainer? = null,
        guest: Boolean = true,
        pages: List<OnboardingPage> = emptyList(),
        clear: (suspend () -> Result<Unit>)? = null,
        signIn: SignInOpener? = null,
    ) {
        val lifecycle = LifecycleRegistry()
        val state = StateKeeperDispatcher(saved)
        val back = BackDispatcher()
        val root: RootComponent

        init {
            val appearance = Appearance(storage)
            val auth = AuthDependencies(
                AuthOptions(),
                loginViewModel = { message ->
                    LoginViewModel(
                        LoginUseCase(repository),
                        CompleteMfaLoginUseCase(repository),
                        EnrolAtSignInUseCase(repository),
                        message,
                        Dispatchers.Unconfined,
                    )
                },
                formViewModel = { _, _, _ -> error("No test here opens a form") },
                signIn = signIn,
            )
            val logout = LogoutUseCase(repository)
            root = RootComponent(
                componentContext = DefaultComponentContext(lifecycle, state, InstanceKeeperDispatcher(), back),
                dependencies = RootDependencies(
                    isSignedIn = { hasSession },
                    appEvents = events.events,
                    onboarding = Onboarding(pages, storage),
                    auth = auth,
                    main = MainDependencies(
                        home = HomeResources(),
                        tabs = shell.tabs,
                        covers = shell.covers,
                        inboxViewModel = { InboxViewModel(inbox, Dispatchers.Unconfined) },
                        auth = auth,
                        onPendingAction = { pending, _ -> ran += pending },
                        viewModel = {
                            MainViewModel(
                                emptyList(),
                                shell.tabs,
                                GetCurrentUserUseCase(repository),
                                Dispatchers.Unconfined,
                                allSettings = listOf(SettingsSection("Mine", items)),
                                loadsAtStart = !guest,
                            )
                        },
                        accountViewModel = { AccountViewModel(logout, { 0 }, Dispatchers.Unconfined) },
                        account = accountDependencies(appearance = appearance),
                    ),
                    isOnline = MutableStateFlow(true),
                    requestSync = { syncRequests++ },
                    guest = if (guest) GuestAccess(clear ?: { logout() }, storage) else null,
                    onSessionEnded = { ended += endState() },
                ),
                words = Words(FakeKeyValueStorage()),
                appearance = appearance,
                context = Dispatchers.Unconfined,
            )
            lifecycle.resume()
        }

        // Through text, as a saved state is after the process was killed.
        fun savedText(): String = Json.encodeToString(SerializableContainer.serializer(), state.save())

        val main: MainComponent get() = assertIs<RootComponent.Child.Main>(root.stack.value.active.instance).component
        val cover get() = main.covers.value.active.configuration
        val tab get() = main.stack.value.active.configuration

        val screen: Screen
            get() = assertIs<Screen>(
                assertIs<MainComponent.CoverChild.Screen>(main.covers.value.active.instance).content,
            )

        fun signIn() {
            val auth = assertIs<MainComponent.CoverChild.SignIn>(main.covers.value.active.instance).component
            val login = assertIs<AuthComponent.Child.Login>(
                auth.stack.value.active.instance,
            ).viewModel
            login.onIntent(LoginIntent.EmailChanged("me@example.com"))
            login.onIntent(LoginIntent.PasswordChanged("typedSecret1"))
            hasSession = true
            login.onIntent(LoginIntent.Submit)
        }
    }

    @Test
    fun `the product's sign-in screen is told what waits and runs it once`() {
        val requests = mutableListOf<SignInRequest>()
        val host = Host(
            signIn = { _, request ->
                requests += request
                object : ScreenContent {
                    @Composable
                    override fun Content() = Unit
                }
            },
        )

        host.main.withSession(SAVE_ITEM)
        val request = requests.single()
        assertEquals(SAVE_ITEM, request.pending)
        assertNull(request.message)

        // As a sign-up that signs in does, and then says so twice.
        hasSession = true
        request.onSignedIn()
        request.onSignedIn()

        assertEquals(listOf(SAVE_ITEM), ran)
        assertEquals(MainComponent.Cover.None, host.cover)
        assertEquals(false, host.main.viewModel.currentState.isGuest)
    }

    @Test
    fun `leaving the product's sign-in screen drops what waited`() {
        val requests = mutableListOf<SignInRequest>()
        val host = Host(
            signIn = { _, request ->
                requests += request
                object : ScreenContent {
                    @Composable
                    override fun Content() = Unit
                }
            },
        )

        host.main.withSession(SAVE_ITEM)
        assertNotNull(requests.single().onCancel).invoke()

        assertEquals(MainComponent.Cover.None, host.cover)
        assertEquals(emptyList(), ran)
    }

    private fun restore(saved: String) = Host(Json.decodeFromString(SerializableContainer.serializer(), saved))

    @Test
    fun `without a session a guest sees the tabs and is asked for nothing`() {
        val host = Host()

        assertEquals(MainComponent.Config.Home, host.tab)
        assertEquals(MainComponent.Cover.None, host.cover)
        assertTrue(host.main.viewModel.currentState.isGuest)
        assertTrue(host.main.viewModel.currentState.tabs.isEmpty())
        assertFalse(host.main.isSignedIn.value)
        assertEquals(0, syncRequests)
    }

    @Test
    fun `the inbox is not asked for and cannot be selected by a guest`() {
        val host = Host()

        host.main.selectTab(TabIds.INBOX)

        assertEquals(MainComponent.Config.Home, host.tab)
        assertTrue(inbox.calls.isEmpty())
        host.main.signIn()
        host.signIn()
        assertEquals(listOf("count"), inbox.calls)
    }

    @Test
    fun `an app that sets nothing still asks for sign-in first`() {
        assertIs<RootComponent.Child.Auth>(Host(guest = false).root.stack.value.active.instance)
    }

    @Test
    fun `a guest is shown only the settings offered to guests`() {
        val settings = Host().main.viewModel.currentState.settings

        assertEquals(listOf("help"), settings.flatMap { it.items }.map { it.id })
    }

    @Test
    fun `intro pages lead a guest to the tabs`() {
        val host = Host(pages = listOf(OnboardingPage("Welcome", "Hello")))

        assertIs<RootComponent.Child.Onboarding>(host.root.stack.value.active.instance).component.finish()

        assertEquals(MainComponent.Cover.None, host.cover)
    }

    @Test
    fun `what a guest asks for runs once after signing in on the screen that asked`() {
        val host = Host()
        host.main.cover("detail", "a")
        val asked = host.screen

        asked.navigator.withSession(SAVE_ITEM)
        assertIs<MainComponent.Cover.SignIn>(host.cover)
        assertTrue(ran.isEmpty())
        host.signIn()

        assertEquals(listOf(SAVE_ITEM), ran)
        assertSame(asked, host.screen)
        assertFalse(host.main.viewModel.currentState.isGuest)
        assertEquals("me", host.main.viewModel.currentState.user?.username)
        assertEquals(1, syncRequests)

        host.lifecycle.resume()
        assertEquals(1, ran.size)
    }

    @Test
    fun `asking twice opens one sign-in and keeps the last request`() {
        val host = Host()

        host.main.withSession(PendingAction("first"))
        host.main.withSession(SAVE_ITEM)

        assertEquals(2, host.main.covers.value.items.size)
        host.signIn()
        assertEquals(listOf(SAVE_ITEM), ran)
    }

    @Test
    fun `leaving sign-in drops what was waiting`() {
        val host = Host()
        host.main.cover("detail", "a")
        host.main.withSession(SAVE_ITEM)

        assertTrue(host.back.back())
        assertEquals(DETAIL, host.cover)
        host.main.signIn()
        host.signIn()

        assertTrue(ran.isEmpty())
        assertEquals(DETAIL, host.cover)
    }

    @Test
    fun `someone signed in is not asked again`() {
        hasSession = true
        val host = Host()

        host.main.withSession(SAVE_ITEM)
        host.main.signIn()

        assertEquals(listOf(SAVE_ITEM), ran)
        assertEquals(MainComponent.Cover.None, host.cover)
    }

    @Test
    fun `what was waiting survives the process being killed without the typed password`() {
        val before = Host()
        before.main.withSession(SAVE_ITEM)
        val login = assertIs<MainComponent.CoverChild.SignIn>(before.main.covers.value.active.instance).component
        assertIs<AuthComponent.Child.Login>(
            login.stack.value.active.instance,
        ).viewModel.onIntent(LoginIntent.PasswordChanged("typedSecret1"))
        val saved = before.savedText()
        assertFalse("typedSecret1" in saved)

        val after = restore(saved)
        assertEquals(MainComponent.Cover.SignIn(SAVE_ITEM), after.cover)
        after.signIn()

        assertEquals(listOf(SAVE_ITEM), ran)
        assertEquals(MainComponent.Cover.None, after.cover)
    }

    @Test
    fun `a process killed between signing in and running it runs it once`() {
        val before = Host()
        before.main.withSession(SAVE_ITEM)
        val saved = before.savedText()
        hasSession = true

        val after = restore(saved)

        assertEquals(listOf(SAVE_ITEM), ran)
        assertEquals(MainComponent.Cover.None, after.cover)
        restore(after.savedText())
        assertEquals(1, ran.size)
    }

    @Test
    fun `a session that ends keeps the place builds it anew and clears the data`() {
        hasSession = true
        val host = Host()
        host.main.select(MainComponent.Config.Account)
        host.main.cover("detail", "a")
        val main = host.main
        val screen = host.screen

        hasSession = false
        events.tryEmit(AppEvent.SessionExpired)

        assertEquals(MainComponent.Config.Account, host.tab)
        assertEquals(DETAIL, host.cover)
        assertNotSame(main, host.main)
        assertNotSame(screen, host.screen)
        assertNull(host.main.viewModel.currentState.user)
        assertTrue(host.main.viewModel.currentState.isGuest)
        assertEquals(1, repository.logoutCallCount)
        assertEquals("session.expired", host.main.notice.message.value)

        host.main.notice.shown()
        events.tryEmit(AppEvent.SessionExpired)
        assertNull(host.main.notice.message.value)
        assertEquals(1, repository.logoutCallCount)
    }

    @Test
    fun `a session the product closes clears the data and says the own words of the product`() {
        hasSession = true
        val host = Host()

        hasSession = false
        events.tryEmit(AppEvent.SessionClosed("account.deleted"))

        assertTrue(host.main.viewModel.currentState.isGuest)
        assertEquals(1, repository.logoutCallCount)
        assertEquals("account.deleted", host.main.notice.message.value)
    }

    @Test
    fun `a tab only that user could see gives way to Home when the session ends`() {
        hasSession = true
        val host = Host()
        host.main.select(MEMBERS)

        hasSession = false
        events.tryEmit(AppEvent.SessionExpired)

        assertEquals(MainComponent.Config.Home, host.tab)
        host.main.selectTab("members")
        assertEquals(MainComponent.Config.Home, host.tab)
        host.main.selectTab(TabIds.ACCOUNT)
        assertEquals(MainComponent.Config.Account, host.tab)
    }

    @Test
    fun `signing in shows the tabs that the user may see`() {
        val host = Host()
        host.main.withSession(SAVE_ITEM)

        host.signIn()

        assertEquals(listOf("members"), host.main.viewModel.currentState.tabs.map { it.id })
    }

    @Test
    fun `an announcement that arrives after a new sign-in ends nothing`() {
        hasSession = true
        val host = Host()
        val main = host.main

        events.tryEmit(AppEvent.SessionExpired)

        assertSame(main, host.main)
        assertEquals(0, repository.logoutCallCount)
    }

    @Test
    fun `a session that ended while the app was closed is cleared at the next start`() {
        hasSession = true
        val before = Host()
        before.main.cover("detail", "a")
        val saved = before.savedText()
        hasSession = false

        val after = restore(saved)

        assertEquals(1, repository.logoutCallCount)
        assertEquals(1, ended.size)
        assertEquals(DETAIL, after.cover)
        assertEquals("session.expired", after.main.notice.message.value)
    }

    @Test
    fun `data that could not be cleared is tried again at the next start`() {
        hasSession = true
        Host()
        hasSession = false
        repository.logoutResult = Result.Error(NetworkError.DatabaseError())

        Host()
        Host()

        assertEquals(2, repository.logoutCallCount)
    }

    private fun Host.watchEnd() {
        val tabs = main
        endState = { "signedIn=${tabs.isSignedIn.value} rebuilt=${main !== tabs}" }
    }

    @Test
    fun `the product is told of an ended session before the tabs are built again`() {
        hasSession = true
        val host = Host()
        host.watchEnd()

        hasSession = false
        events.tryEmit(AppEvent.SessionExpired)

        assertEquals(listOf("signedIn=true rebuilt=false"), ended)
    }

    @Test
    fun `the product is told of a sign-out before anyone can sign in`() {
        hasSession = true
        val host = Host()
        host.main.select(MainComponent.Config.Account)
        val account = assertIs<MainComponent.Child.Account>(host.main.stack.value.active.instance).component
        host.watchEnd()

        hasSession = false
        account.viewModel.onIntent(AccountIntent.SignOut)
        account.viewModel.onIntent(AccountIntent.ConfirmSignOut)

        assertEquals(listOf("signedIn=true rebuilt=false"), ended)
    }

    @Test
    fun `nobody can sign in while the ended session's data is still being deleted`() {
        hasSession = true
        val deleting = CompletableDeferred<Result<Unit>>()
        val host = Host(clear = { deleting.await() })

        hasSession = false
        events.tryEmit(AppEvent.SessionExpired)
        host.main.signIn()

        assertEquals(1, ended.size)
        assertEquals(MainComponent.Cover.None, host.cover)

        deleting.complete(Result.Success(Unit))
        host.main.signIn()
        assertIs<MainComponent.Cover.SignIn>(host.cover)
    }

    @Test
    fun `a first start as a guest clears nothing`() {
        Host()

        assertEquals(0, repository.logoutCallCount)
    }

    @Test
    fun `signing out leaves a guest on Account`() = runTest {
        hasSession = true
        val host = Host()
        host.main.select(MainComponent.Config.Account)
        val account = assertIs<MainComponent.Child.Account>(host.main.stack.value.active.instance).component

        hasSession = false
        account.viewModel.onIntent(AccountIntent.SignOut)
        account.viewModel.onIntent(AccountIntent.ConfirmSignOut)

        assertEquals(MainComponent.Config.Account, host.tab)
        assertTrue(host.main.viewModel.currentState.isGuest)
        assertNull(host.main.notice.message.value)
        Host()
        assertEquals(1, repository.logoutCallCount)
    }
}
