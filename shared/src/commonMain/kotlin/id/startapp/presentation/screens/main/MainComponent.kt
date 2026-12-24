package id.startapp.presentation.screens.main

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.active
import com.arkivanov.decompose.router.stack.bringToFront
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.backhandler.BackCallback
import com.arkivanov.essenty.instancekeeper.getOrCreate
import com.arkivanov.essenty.lifecycle.doOnStart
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

private const val HOME_ID = "home"
private const val MAIN_KEY = "main"
private const val ACCOUNT_KEY = "account"
private const val INBOX_KEY = "inbox"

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
)

/**
 * The tabs of a signed-in user: Home, the product's tabs, the inbox if switched on, Account. Each keeps its own screens
 * while another shows. Back closes what is open in the tab, then returns to Home, then leaves.
 *
 * @param onSignedOut receives why something was left on the device, as a key of the words table
 */
class MainComponent(
    componentContext: ComponentContext,
    private val dependencies: MainDependencies,
    val isOnline: Flow<Boolean>,
    onSignedOut: (problem: String?) -> Unit,
    private val context: CoroutineContext,
) : ComponentContext by componentContext {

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
        navigation.bringToFront(tab)
        if (tab == Config.Inbox) inbox?.onIntent(InboxIntent.Refresh)
    }

    private fun child(config: Config, childContext: ComponentContext): Child = when (config) {
        Config.Home -> home(childContext)
        is Config.Product -> product(config.id, childContext)
        Config.Inbox -> inbox?.let { Child.Inbox(it) } ?: Child.Removed
        Config.Account -> Child.Account(
            AccountComponent(childContext, viewModel, account, dependencies.account, context),
        )
    }

    private fun home(childContext: ComponentContext): Child {
        val opener = dependencies.homeScreen
            ?: return Child.Home(HomeComponent(childContext, viewModel, dependencies.home))
        return Child.ProductHome(
            opener.open(
                componentContext = childContext,
                id = HOME_ID,
                permissions = { viewModel.currentState.permissions },
                onClose = {},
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
            ),
        )
    }
}
