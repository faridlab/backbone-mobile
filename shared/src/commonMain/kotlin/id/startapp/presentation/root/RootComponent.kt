package id.startapp.presentation.root

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.active
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.replaceAll
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.lifecycle.doOnStart
import com.arkivanov.essenty.lifecycle.doOnStop
import id.startapp.infrastructure.events.AppEvent
import id.startapp.presentation.appearance.Appearance
import id.startapp.presentation.screens.auth.AuthComponent
import id.startapp.presentation.screens.auth.AuthDependencies
import id.startapp.presentation.screens.main.MainComponent
import id.startapp.presentation.screens.main.MainDependencies
import id.startapp.presentation.screens.onboarding.Onboarding
import id.startapp.presentation.screens.onboarding.OnboardingComponent
import id.startapp.presentation.shell.Brand
import id.startapp.presentation.util.scope
import id.startapp.presentation.words.Words
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

private const val SESSION_EXPIRED_MESSAGE = "session.expired"

/** What the app's navigation needs from the rest of the app. */
class RootDependencies(
    val isSignedIn: suspend () -> Boolean,
    val appEvents: Flow<AppEvent>,
    val onboarding: Onboarding,
    val auth: AuthDependencies,
    val main: MainDependencies,
    val isOnline: Flow<Boolean>,
    val requestSync: () -> Unit,
)

/**
 * Decides which part of the app shows: Splash while the stored session is looked up, then the
 * intro pages if this device has not seen them, then the sign-in screens or the signed-in tabs.
 * A session that ends returns to sign-in.
 */
class RootComponent(
    componentContext: ComponentContext,
    private val dependencies: RootDependencies,
    /** The words every screen shows; its saved language is read before leaving Splash. */
    val words: Words,
    /** Light or dark; read before leaving Splash, and nothing is drawn until it is known. */
    val appearance: Appearance,
    val brand: Brand = Brand(),
    private val context: CoroutineContext = Dispatchers.Main.immediate,
) : ComponentContext by componentContext {

    @Serializable
    sealed interface Config {
        @Serializable
        data object Splash : Config

        @Serializable
        data object Onboarding : Config

        @Serializable
        data class Auth(val message: String? = null) : Config

        @Serializable
        data object Main : Config
    }

    sealed interface Child {
        data object Splash : Child
        class Onboarding(val component: OnboardingComponent) : Child
        class Auth(val component: AuthComponent) : Child
        class Main(val component: MainComponent) : Child
    }

    private val navigation = StackNavigation<Config>()
    private val scope: CoroutineScope = scope(context)

    val stack: Value<ChildStack<Config, Child>> = childStack(
        source = navigation,
        serializer = Config.serializer(),
        initialConfiguration = Config.Splash,
        childFactory = ::child,
    )

    init {
        scope.launch {
            dependencies.appEvents.collect { event ->
                val shown = stack.active.configuration
                val canEnd = shown !is Config.Auth && shown != Config.Onboarding
                if (event == AppEvent.SessionExpired && canEnd) {
                    navigation.replaceAll(Config.Auth(SESSION_EXPIRED_MESSAGE))
                }
            }
        }
        scope.launch { leaveSplash() }
    }

    // Also covers a restored Main whose session ended while the app was not running.
    private suspend fun leaveSplash() {
        // Before leaving Splash, so that no screen shows in another language first.
        words.load()
        appearance.load()
        val signedIn = dependencies.isSignedIn()
        // The pages introduce the app before signing in, so someone signed in is past them.
        if (signedIn) dependencies.onboarding.markSeen()
        val needsOnboarding = dependencies.onboarding.isNeeded()
        val current = stack.active.configuration
        val isStarting = current == Config.Splash || current == Config.Onboarding
        when {
            current is Config.Auth -> Unit
            isStarting && needsOnboarding -> navigation.replaceAll(Config.Onboarding)
            !signedIn -> navigation.replaceAll(Config.Auth())
            isStarting -> navigation.replaceAll(Config.Main)
        }
    }

    private fun leaveOnboarding(seen: Boolean) {
        scope.launch {
            if (seen) dependencies.onboarding.markSeen()
            val next = if (dependencies.isSignedIn()) Config.Main else Config.Auth()
            if (stack.active.configuration == Config.Onboarding) navigation.replaceAll(next)
        }
    }

    private fun child(config: Config, childContext: ComponentContext): Child = when (config) {
        Config.Splash -> Child.Splash
        Config.Onboarding -> Child.Onboarding(
            OnboardingComponent(
                componentContext = childContext,
                pages = dependencies.onboarding.pages,
                finish = { leaveOnboarding(seen = true) },
                passOver = { leaveOnboarding(seen = false) },
            ),
        )
        is Config.Auth -> Child.Auth(
            AuthComponent(
                componentContext = childContext,
                message = config.message,
                dependencies = dependencies.auth,
                onSignedIn = { navigation.replaceAll(Config.Main) },
                context = context,
            ),
        )
        Config.Main -> mainChild(childContext)
    }

    private fun mainChild(childContext: ComponentContext): Child {
        syncWhileInUse(childContext)
        return Child.Main(
            MainComponent(
                componentContext = childContext,
                dependencies = dependencies.main,
                isOnline = dependencies.isOnline,
                onSignedOut = { problem -> navigation.replaceAll(Config.Auth(problem)) },
                context = context,
            ),
        )
    }

    /**
     * Asks for a sync each time the app is in front with a connection. Main exists only with a
     * session, so this covers signing in, opening the app, returning to it and coming back online.
     */
    private fun syncWhileInUse(main: ComponentContext) {
        val isInFront = MutableStateFlow(false)
        main.lifecycle.doOnStart { isInFront.value = true }
        main.lifecycle.doOnStop { isInFront.value = false }
        main.scope(context).launch {
            combine(isInFront, dependencies.isOnline) { inFront, online -> inFront && online }
                .distinctUntilChanged()
                .filter { it }
                .collect { dependencies.requestSync() }
        }
    }
}
