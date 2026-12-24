package id.startapp.presentation.root

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.active
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.replaceAll
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.instancekeeper.getOrCreate
import com.arkivanov.essenty.lifecycle.doOnDestroy
import com.arkivanov.essenty.lifecycle.doOnStart
import com.arkivanov.essenty.lifecycle.doOnStop
import id.startapp.infrastructure.events.AppEvent
import id.startapp.presentation.screens.home.HomeComponent
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.home.HomeViewModel
import id.startapp.presentation.screens.login.LoginViewModel
import id.startapp.presentation.words.Words
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

private const val SESSION_EXPIRED_MESSAGE = "session.expired"

/** What the app's navigation needs from the rest of the app. */
class RootDependencies(
    val isSignedIn: suspend () -> Boolean,
    val appEvents: Flow<AppEvent>,
    val loginViewModel: (message: String?) -> LoginViewModel,
    val homeViewModel: () -> HomeViewModel,
    val homeResources: HomeResources,
    val isOnline: Flow<Boolean>,
    val requestSync: () -> Unit,
)

/**
 * Decides which screen shows: Splash while the stored session is looked up, then Login or Home.
 * A session that ends returns to Login.
 */
class RootComponent(
    componentContext: ComponentContext,
    private val dependencies: RootDependencies,
    /** The words every screen shows; its saved language is read before leaving Splash. */
    val words: Words,
    private val context: CoroutineContext = Dispatchers.Main.immediate,
) : ComponentContext by componentContext {

    @Serializable
    sealed interface Config {
        @Serializable
        data object Splash : Config

        @Serializable
        data class Login(val message: String? = null) : Config

        @Serializable
        data object Home : Config
    }

    sealed interface Child {
        data object Splash : Child
        class Login(val viewModel: LoginViewModel) : Child
        class Home(val component: HomeComponent) : Child
    }

    private val navigation = StackNavigation<Config>()

    val stack: Value<ChildStack<Config, Child>> = childStack(
        source = navigation,
        serializer = Config.serializer(),
        initialConfiguration = Config.Splash,
        childFactory = ::child,
    )

    init {
        val scope = scopeOf(this)
        scope.launch {
            dependencies.appEvents.collect { event ->
                if (event == AppEvent.SessionExpired && stack.active.configuration !is Config.Login) {
                    navigation.replaceAll(Config.Login(SESSION_EXPIRED_MESSAGE))
                }
            }
        }
        // Also covers a restored Home whose session ended while the app was not running.
        scope.launch {
            // Before leaving Splash, so that no screen shows in another language first.
            words.load()
            val signedIn = dependencies.isSignedIn()
            val current = stack.active.configuration
            when {
                current is Config.Login -> Unit
                !signedIn -> navigation.replaceAll(Config.Login())
                current is Config.Splash -> navigation.replaceAll(Config.Home)
            }
        }
    }

    private fun child(config: Config, childContext: ComponentContext): Child = when (config) {
        Config.Splash -> Child.Splash
        is Config.Login -> loginChild(config, childContext)
        Config.Home -> homeChild(childContext)
    }

    private fun loginChild(config: Config.Login, childContext: ComponentContext): Child {
        val viewModel = childContext.instanceKeeper.getOrCreate { dependencies.loginViewModel(config.message) }
        scopeOf(childContext).launch {
            viewModel.state.first { it.isSignedIn }
            navigation.replaceAll(Config.Home)
        }
        return Child.Login(viewModel)
    }

    private fun homeChild(childContext: ComponentContext): Child {
        val viewModel = childContext.instanceKeeper.getOrCreate { dependencies.homeViewModel() }
        scopeOf(childContext).launch {
            val signedOut = viewModel.state.first { it.isSignedOut }
            navigation.replaceAll(Config.Login(signedOut.signOutProblem))
        }
        syncWhileInUse(childContext)
        return Child.Home(HomeComponent(childContext, viewModel, dependencies.homeResources))
    }

    /**
     * Asks for a sync each time the app is in front with a connection. Home exists only with a
     * session, so this covers signing in, opening the app, returning to it and coming back online.
     */
    private fun syncWhileInUse(home: ComponentContext) {
        val isInFront = MutableStateFlow(false)
        home.lifecycle.doOnStart { isInFront.value = true }
        home.lifecycle.doOnStop { isInFront.value = false }
        scopeOf(home).launch {
            combine(isInFront, dependencies.isOnline) { inFront, online -> inFront && online }
                .distinctUntilChanged()
                .filter { it }
                .collect { dependencies.requestSync() }
        }
    }

    /** A scope that ends with the component. */
    private fun scopeOf(owner: ComponentContext): CoroutineScope {
        val scope = CoroutineScope(context + Job())
        owner.lifecycle.doOnDestroy { scope.cancel() }
        return scope
    }
}
