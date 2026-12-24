package id.startapp.presentation.screens.main

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.active
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.navigate
import com.arkivanov.decompose.router.stack.pop
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.backhandler.BackCallback
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.backhandler.BackHandler
import com.arkivanov.essenty.instancekeeper.getOrCreate
import com.arkivanov.essenty.lifecycle.doOnStart
import com.arkivanov.essenty.statekeeper.SerializableContainer
import id.startapp.presentation.navigation.AppNavigator
import id.startapp.presentation.navigation.TabIds
import id.startapp.presentation.navigation.popOnBack
import id.startapp.presentation.screens.account.AccountComponent
import id.startapp.presentation.screens.account.AccountDependencies
import id.startapp.presentation.screens.account.AccountViewModel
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
import kotlinx.serialization.builtins.ListSerializer

private const val MAIN_KEY = "main"
private const val ACCOUNT_KEY = "account"
private const val INBOX_KEY = "inbox"
private const val COVERS_KEY = "covers"

/** Above the tabs' own back handling. */
private const val COVER_PRIORITY = 1

/** What the signed-in part of the app needs from the rest of the app. */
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
)

/**
 * The tabs of a signed-in user: Home, the product's tabs, the inbox if switched on, Account. Each keeps its own screens
 * while another shows. Full screens of the product's can cover them all. Back closes the top full screen, then what
 * is open in the tab, then returns to Home, then leaves.
 *
 * @param onSignedOut receives why something was left on the device, as a key of the words table
 */
class MainComponent(
    componentContext: ComponentContext,
    private val dependencies: MainDependencies,
    val isOnline: Flow<Boolean>,
    onSignedOut: (problem: String?) -> Unit,
    private val context: CoroutineContext,
) : ComponentContext by componentContext, AppNavigator {

    /** What is above the tabs. [None] is always at the bottom, so that the first full screen can be closed. */
    @Serializable
    sealed interface Cover {
        @Serializable
        data object None : Cover

        @Serializable
        data class Screen(val screen: String, val id: String) : Cover
    }

    sealed interface CoverChild {
        data object None : CoverChild
        class Screen(val content: ScreenContent) : CoverChild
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

    private val navigation = StackNavigation<Config>()
    private val backToHome = BackCallback(isEnabled = false) { select(Config.Home) }

    val stack: Value<ChildStack<Config, Child>>

    private val coverNavigation = StackNavigation<Cover>()

    // A dispatcher of their own, so that the full screens go before whatever is open in a tab.
    private val coverBack = BackDispatcher()
    private val coverContext = DefaultComponentContext(lifecycle, stateKeeper, instanceKeeper, coverBack)

    /** Where the full screens' back handling is registered. */
    val coverBackHandler: BackHandler get() = coverContext.backHandler

    val covers: Value<ChildStack<Cover, CoverChild>>

    init {
        // Registered before the tabs' own callbacks, which therefore win while they have a screen to close.
        backHandler.register(backToHome)
        stack = childStack(
            source = navigation,
            serializer = Config.serializer(),
            initialConfiguration = Config.Home,
            childFactory = ::child,
        )
        stack.subscribe { backToHome.isEnabled = it.active.configuration != Config.Home }
        registerCoverBack()
        covers = coverContext.childStack(
            source = coverNavigation,
            key = COVERS_KEY,
            saveStack = { SerializableContainer(it, ListSerializer(Cover.serializer())) },
            // A screen may have been removed by an update since the state was saved.
            restoreStack = { saved -> saved.consume(ListSerializer(Cover.serializer()))?.filter(::isOffered) },
            initialStack = { listOf(Cover.None) },
            childFactory = ::coverChild,
        )
        coverBack.popOnBack(covers, ::closeCover)

        // At the start and on each return to the app; there is no timer.
        inbox?.let { inbox ->
            lifecycle.doOnStart {
                val isShown = stack.active.configuration == Config.Inbox
                inbox.onIntent(if (isShown) InboxIntent.Refresh else InboxIntent.RefreshCount)
            }
        }

        val scope = scope(context)
        dependencies.tabs.forEach { tab ->
            val counts = tab.badge ?: return@forEach
            scope.launch { counts.collect { count -> badgeCounts.update { it + (tab.id to count) } } }
        }
        scope.launch {
            val state = viewModel.state.first { !it.isLoading }
            // A restored tab that the user may no longer see, or that an update removed.
            val shown = stack.active.configuration
            val isGone = shown is Config.Product && state.tabs.none { it.id == shown.id }
            if (isGone || (shown == Config.Inbox && inbox == null)) select(Config.Home)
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

    override fun cover(screen: String, id: String) {
        require(screen in dependencies.covers) { "AppShell.covers has no screen named '$screen'" }
        val cover = Cover.Screen(screen, id)
        coverNavigation.navigate { it - cover + cover }
    }

    override fun closeCover() {
        coverNavigation.pop()
    }

    override fun selectTab(id: String) {
        coverNavigation.navigate { it.take(1) }
        val tab = when {
            viewModel.currentState.tabs.any { it.id == id } -> Config.Product(id)
            dependencies.tabs.any { it.id == id } -> null
            id == TabIds.HOME -> Config.Home
            id == TabIds.ACCOUNT -> Config.Account
            id == TabIds.INBOX && inbox != null -> Config.Inbox
            else -> null
        }
        tab?.let(::select)
    }

    /** Hands the system's back button and gesture to the full screens while one is open. */
    private fun registerCoverBack() {
        val callback = BackCallback(
            isEnabled = false,
            priority = COVER_PRIORITY,
            onBackStarted = { coverBack.startPredictiveBack(it) },
            onBackProgressed = { coverBack.progressPredictiveBack(it) },
            onBackCancelled = { coverBack.cancelPredictiveBack() },
            onBack = { coverBack.back() },
        )
        coverBack.addEnabledChangedListener { callback.isEnabled = it }
        backHandler.register(callback)
    }

    private fun isOffered(cover: Cover): Boolean = cover !is Cover.Screen || cover.screen in dependencies.covers

    private fun coverChild(cover: Cover, childContext: ComponentContext): CoverChild = when (cover) {
        Cover.None -> CoverChild.None
        is Cover.Screen -> CoverChild.Screen(
            dependencies.covers.getValue(cover.screen).open(
                componentContext = childContext,
                id = cover.id,
                permissions = { viewModel.currentState.permissions },
                onClose = { coverNavigation.navigate { it - cover } },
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
