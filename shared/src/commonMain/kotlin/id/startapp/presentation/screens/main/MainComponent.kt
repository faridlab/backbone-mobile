package id.startapp.presentation.screens.main

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.active
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.navigate
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.backhandler.BackCallback
import com.arkivanov.essenty.backhandler.BackHandler
import com.arkivanov.essenty.instancekeeper.InstanceKeeper
import com.arkivanov.essenty.instancekeeper.getOrCreate
import com.arkivanov.essenty.lifecycle.doOnStart
import id.startapp.presentation.navigation.AppNavigator
import id.startapp.presentation.navigation.PendingAction
import id.startapp.presentation.navigation.TabIds
import id.startapp.presentation.root.Session
import id.startapp.presentation.screens.account.AccountComponent
import id.startapp.presentation.screens.account.AccountDependencies
import id.startapp.presentation.screens.account.AccountViewModel
import id.startapp.presentation.screens.auth.AuthComponent
import id.startapp.presentation.screens.auth.AuthDependencies
import id.startapp.presentation.screens.home.HomeComponent
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.screens.home.ScreenOpener
import id.startapp.presentation.screens.inbox.InboxIntent
import id.startapp.presentation.screens.inbox.InboxViewModel
import id.startapp.presentation.shell.AppTab
import id.startapp.presentation.util.scope
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

private const val MAIN_KEY = "main"
private const val ACCOUNT_KEY = "account"
private const val INBOX_KEY = "inbox"
private const val NOTICE_KEY = "notice"

/** What the signed-in part of the app needs from the rest of the app. */
@Suppress("LongParameterList") // Named arguments, one for each thing the tabs are built from.
class MainDependencies(
    val home: HomeResources,
    /** The product's tabs, all of them; [MainViewModel] decides which the user sees. */
    val tabs: List<AppTab>,
    val viewModel: () -> MainViewModel,
    val accountViewModel: () -> AccountViewModel,
    /** Null leaves the inbox tab out. */
    val inboxViewModel: (() -> InboxViewModel)? = null,
    val account: AccountDependencies,
    /** What the product shows on the Home tab; null keeps the list of [home]. */
    val homeScreen: ScreenOpener? = null,
    /** The product's full screens, by name. */
    val covers: Map<String, ScreenOpener> = emptyMap(),
    /** The sign-in screens a guest is shown; only an app that lets guests in needs them. */
    val auth: AuthDependencies? = null,
    val onPendingAction: (PendingAction, AppNavigator) -> Unit = { _, _ -> },
)

/** Kept like a view model, so that a message is neither lost nor shown again by a rotation. */
class Notice internal constructor(initial: String?) : InstanceKeeper.Instance {
    private val current = MutableStateFlow(initial)

    /** A key of the words table; null when there is nothing to tell. */
    val message: StateFlow<String?> = current

    fun shown() {
        current.value = null
    }
}

/**
 * The tabs of a signed-in user, or of a guest where the app lets guests in: Home, the product's tabs, the inbox if switched on, Account. Each keeps its own screens
 * while another shows. Full screens of the product's can cover them all. Back closes the top full screen, then what
 * is open in the tab, then returns to Home, then leaves.
 *
 * @param onSignedOut receives why something was left on the device, as a key of the words table
 * @param start what to open with when nothing was saved
 */
class MainComponent(
    componentContext: ComponentContext,
    private val dependencies: MainDependencies,
    val isOnline: Flow<Boolean>,
    onSignedOut: (problem: String?) -> Unit,
    private val context: CoroutineContext,
    private val sessionLink: SessionLink = SessionLink(),
    start: Start = Start(),
) : ComponentContext by componentContext, AppNavigator {

    /**
     * @property session whether somebody is signed in
     * @property onSignedIn a guest signed in on the sign-in screen this opened
     */
    class SessionLink(val session: Session = Session(), val onSignedIn: () -> Unit = {})

    /**
     * @property place the tab and full screens to show
     * @property notice what to tell the person once, as a key of the words table
     */
    class Start(val place: Place = Place(), val notice: String? = null)

    /** Where the person is: enough to open the same screens again with nothing left in them. */
    @Serializable
    data class Place(val tab: Config = Config.Home, val covers: List<Cover.Screen> = emptyList())

    /** What is above the tabs. [None] is always at the bottom, so that the first full screen can be closed. */
    @Serializable
    sealed interface Cover {
        @Serializable
        data object None : Cover

        @Serializable
        data class Screen(val screen: String, val id: String) : Cover

        /** Sign-in, opened for a guest, with what waits for it. */
        @Serializable
        data class SignIn(val pending: PendingAction? = null) : Cover
    }

    sealed interface CoverChild {
        data object None : CoverChild
        class Screen(val content: ScreenContent) : CoverChild
        class SignIn(val component: AuthComponent) : CoverChild
    }

    @Serializable
    sealed interface Config {
        @Serializable
        data object Home : Config

        @Serializable
        data class Product(val id: String) : Config

        @Serializable
        data object Inbox : Config

        @Serializable
        data object Account : Config
    }

    sealed interface Child {
        class Home(val component: HomeComponent) : Child

        /** The product's own screens on the Home tab. */
        class ProductHome(val content: ScreenContent) : Child
        class Product(val content: ScreenContent) : Child
        class Account(val component: AccountComponent) : Child
        class Inbox(val viewModel: InboxViewModel) : Child

        /** A restored tab that an update of the app removed or switched off; gives way to Home at once. */
        data object Removed : Child
    }

    val viewModel: MainViewModel = instanceKeeper.getOrCreate(MAIN_KEY) { dependencies.viewModel() }
    private val account = instanceKeeper.getOrCreate(ACCOUNT_KEY) { dependencies.accountViewModel() }

    /** The notification tray, which also counts the badge; null without an inbox. */
    val inbox: InboxViewModel? = dependencies.inboxViewModel?.let { create ->
        instanceKeeper.getOrCreate(INBOX_KEY) { create() }
    }

    private val badgeCounts = MutableStateFlow(emptyMap<String, Int>())

    /** What each product tab's badge counts, by tab id. */
    val badges: StateFlow<Map<String, Int>> = badgeCounts

    private val session = sessionLink.session

    /** What to tell the person once, also across a configuration change. */
    val notice: Notice = instanceKeeper.getOrCreate(NOTICE_KEY) { Notice(start.notice) }

    private val navigation = StackNavigation<Config>()
    private val backToHome = BackCallback(isEnabled = false) { select(Config.Home) }

    val stack: Value<ChildStack<Config, Child>>

    private val coverStack: CoverStack

    /** Where the full screens' back handling is registered. */
    val coverBackHandler: BackHandler get() = coverStack.backHandler

    val covers: Value<ChildStack<Cover, CoverChild>> get() = coverStack.stack

    init {
        // Registered before the tabs' own callbacks, which therefore win while they have a screen to close.
        backHandler.register(backToHome)
        stack = childStack(
            source = navigation,
            serializer = Config.serializer(),
            initialConfiguration = start.place.tab,
            childFactory = ::child,
        )
        stack.subscribe { backToHome.isEnabled = it.active.configuration != Config.Home }
        coverStack = CoverStack(
            parent = this,
            initial = start.place.covers,
            isOffered = { it !is Cover.Screen || it.screen in dependencies.covers },
            child = ::coverChild,
        )

        // At the start and on each return to the app; there is no timer.
        inbox?.let { inbox ->
            lifecycle.doOnStart {
                if (!session.isSignedIn.value) return@doOnStart
                val isShown = stack.active.configuration == Config.Inbox
                inbox.onIntent(if (isShown) InboxIntent.Refresh else InboxIntent.RefreshCount)
            }
        }

        val scope = scope(context)
        dependencies.tabs.forEach { tab ->
            val counts = tab.badge ?: return@forEach
            scope.launch { counts.collect { count -> badgeCounts.update { it + (tab.id to count) } } }
        }
        var wasSignedIn = session.isSignedIn.value
        scope.launch {
            session.changes.collect { isSignedIn ->
                viewModel.onIntent(MainIntent.SessionChanged(isSignedIn))
                if (isSignedIn) {
                    if (!wasSignedIn) inbox?.onIntent(InboxIntent.RefreshCount)
                    // Also after the process was killed between signing in and leaving sign-in.
                    scope.launch { finishSignIn() }
                }
                wasSignedIn = isSignedIn
            }
        }
        scope.launch {
            val state = viewModel.state.first { !it.isLoading }
            // A restored tab that the user may no longer see, or that an update removed.
            val shown = stack.active.configuration
            val isGone = shown is Config.Product && state.tabs.none { it.id == shown.id }
            val hasNoInbox = inbox == null || state.isGuest
            if (isGone || (shown == Config.Inbox && hasNoInbox)) select(Config.Home)
        }
        scope.launch {
            val signedOut = account.state.first { it.isSignedOut }
            onSignedOut(signedOut.signOutProblem)
        }
    }

    fun select(tab: Config) {
        // Not bringToFront, which also drops the other configurations of the same class: the other product tabs.
        navigation.navigate { tabs -> tabs - tab + tab }
        if (tab == Config.Inbox) inbox?.onIntent(InboxIntent.Refresh)
    }

    val place: Place
        get() = Place(
            tab = stack.active.configuration,
            covers = coverStack.items.filterIsInstance<Cover.Screen>(),
        )

    override val isSignedIn: StateFlow<Boolean> get() = session.isSignedIn

    override fun signIn() {
        if (!isSignedIn.value) coverStack.openSignIn(pending = null)
    }

    override fun withSession(pending: PendingAction) {
        if (isSignedIn.value) dependencies.onPendingAction(pending, this) else coverStack.openSignIn(pending)
    }

    private suspend fun finishSignIn() {
        val signIn = coverStack.items.filterIsInstance<Cover.SignIn>().firstOrNull() ?: return
        // Removed first, so that what was waiting can never run a second time.
        coverStack.remove(signIn)
        val pending = signIn.pending ?: return
        // It may select a tab that only this user sees.
        viewModel.state.first { !it.isLoading && !it.isGuest }
        if (isSignedIn.value) dependencies.onPendingAction(pending, this)
    }

    override fun cover(screen: String, id: String) {
        require(screen in dependencies.covers) { "AppShell.covers has no screen named '$screen'" }
        coverStack.push(Cover.Screen(screen, id))
    }

    override fun closeCover() {
        coverStack.pop()
    }

    override fun selectTab(id: String) {
        coverStack.clear()
        val tab = when {
            viewModel.currentState.tabs.any { it.id == id } -> Config.Product(id)
            dependencies.tabs.any { it.id == id } -> null
            id == TabIds.HOME -> Config.Home
            id == TabIds.ACCOUNT -> Config.Account
            id == TabIds.INBOX && inbox != null && !viewModel.currentState.isGuest -> Config.Inbox
            else -> null
        }
        tab?.let(::select)
    }

    private fun coverChild(cover: Cover, childContext: ComponentContext): CoverChild = when (cover) {
        Cover.None -> CoverChild.None
        is Cover.SignIn -> CoverChild.SignIn(
            AuthComponent(
                componentContext = childContext,
                message = null,
                dependencies = checkNotNull(dependencies.auth) { "Guests need the sign-in screens" },
                onSignedIn = sessionLink.onSignedIn,
                context = context,
                onCancel = { coverStack.remove(cover) },
                pending = cover.pending,
            ),
        )
        is Cover.Screen -> CoverChild.Screen(
            dependencies.covers.getValue(cover.screen).open(
                componentContext = childContext,
                id = cover.id,
                permissions = { viewModel.currentState.permissions },
                onClose = { coverStack.remove(cover) },
                navigator = this,
            ),
        )
    }

    private fun child(config: Config, childContext: ComponentContext): Child = when (config) {
        Config.Home -> home(childContext)
        is Config.Product -> product(config.id, childContext)
        Config.Inbox -> inbox?.let { Child.Inbox(it) } ?: Child.Removed
        Config.Account -> Child.Account(
            AccountComponent(childContext, viewModel, account, dependencies.account, this, context),
        )
    }

    private fun home(childContext: ComponentContext): Child {
        val opener = dependencies.homeScreen
            ?: return Child.Home(HomeComponent(childContext, viewModel, dependencies.home, this))
        return Child.ProductHome(
            opener.open(
                componentContext = childContext,
                id = TabIds.HOME,
                permissions = { viewModel.currentState.permissions },
                onClose = {},
                navigator = this,
            ),
        )
    }

    private fun product(id: String, childContext: ComponentContext): Child {
        val tab = dependencies.tabs.find { it.id == id } ?: return Child.Removed
        return Child.Product(
            tab.screen.open(
                componentContext = childContext,
                id = id,
                permissions = { viewModel.currentState.permissions },
                onClose = { select(Config.Home) },
                navigator = this,
            ),
        )
    }
}
