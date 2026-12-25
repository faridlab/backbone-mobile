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
@Suppress("LongParameterList") // Named arguments, one for each thing the navigation asks of the app.
class RootDependencies(
    val isSignedIn: suspend () -> Boolean,
    val appEvents: Flow<AppEvent>,
    val onboarding: Onboarding,
    val auth: AuthDependencies,
    val main: MainDependencies,
    val isOnline: Flow<Boolean>,
    val requestSync: () -> Unit,
    /** Set where guests may use the app; null asks for sign-in first. */
    val guest: GuestAccess? = null,
    /** Lets the product forget the person whose session is over. */
    val onSessionEnded: () -> Unit = {},
)

/**
 * Decides which part of the app shows: Splash while the stored session is looked up, then the
 * intro pages if this device has not seen them, then the sign-in screens or the signed-in tabs.
 * A session that ends returns to sign-in.
 *
 * Where guests are let in, the tabs show with or without a session, and a session that ends leaves
 * the person on the same tab and full screens, built again so that nothing of that session stays.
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

        /** @property visit is raised to build the tabs again, with nothing kept from before */
        @Serializable
        data class Main(val visit: Int = 0, val place: MainComponent.Place = MainComponent.Place()) : Config
    }

    sealed interface Child {
        data object Splash : Child
        class Onboarding(val component: OnboardingComponent) : Child
        class Auth(val component: AuthComponent) : Child
        class Main(val component: MainComponent) : Child
    }

    private val navigation = StackNavigation<Config>()
    private val scope: CoroutineScope = scope(context)
    private val guest = dependencies.guest

    // Without guests, the tabs only ever show with a session.
    private val session = Session(signedIn = if (guest == null) true else null)

    /** What the tabs that are built next tell the person. */
    private var notice: String? = null

    val stack: Value<ChildStack<Config, Child>> = childStack(
        source = navigation,
        serializer = Config.serializer(),
        initialConfiguration = Config.Splash,
        childFactory = ::child,
    )

    init {
        scope.launch {
            dependencies.appEvents.collect { event ->
                when (event) {
                    AppEvent.SessionExpired -> sessionEnded(SESSION_EXPIRED_MESSAGE)
                    is AppEvent.SessionClosed -> sessionEnded(event.notice)
                    else -> Unit
                }
            }
        }
        scope.launch { leaveSplash() }
    }

    private suspend fun sessionEnded(notice: String) {
        if (guest == null) {
            val shown = stack.active.configuration
            val canEnd = shown !is Config.Auth && shown != Config.Onboarding
            if (canEnd) {
                dependencies.onSessionEnded()
                navigation.replaceAll(Config.Auth(notice))
            }
            return
        }
        // A late announcement says nothing about a session that started after it.
        if (!session.isSignedIn.value || dependencies.isSignedIn()) return
        // The gate says signed out only once the data is gone, so that nobody signs in while it is
        // still being deleted and has their own session deleted with it.
        dependencies.onSessionEnded()
        guest.endSession()
        session.set(false)
        rebuildMain(notice)
    }

    // Also covers a restored Main whose session ended while the app was not running.
    private suspend fun leaveSplash() {
        // Before leaving Splash, so that no screen shows in another language first.
        words.load()
        appearance.load()
        val signedIn = dependencies.isSignedIn()
        val endedUnseen = guest != null && !signedIn && guest.wasSignedIn()
        if (endedUnseen) {
            dependencies.onSessionEnded()
            guest?.endSession()
        }
        if (guest != null) {
            if (signedIn) guest.signedIn()
            session.set(signedIn)
        }
        // The pages introduce the app before signing in, so someone signed in is past them.
        if (signedIn) dependencies.onboarding.markSeen()
        val needsOnboarding = dependencies.onboarding.isNeeded()
        val current = stack.active.configuration
        val isStarting = current == Config.Splash || current == Config.Onboarding
        when {
            // Sign-in restored from before the app let guests in gives way to the tabs.
            current is Config.Auth -> if (guest != null) navigation.replaceAll(Config.Main())
            isStarting && needsOnboarding -> navigation.replaceAll(Config.Onboarding)
            guest == null && !signedIn -> navigation.replaceAll(Config.Auth())
            isStarting -> {
                if (endedUnseen) notice = SESSION_EXPIRED_MESSAGE
                navigation.replaceAll(Config.Main())
            }
            endedUnseen -> rebuildMain(SESSION_EXPIRED_MESSAGE)
        }
    }

    private fun finishOnboarding() {
        scope.launch {
            dependencies.onboarding.markSeen()
            val next = if (guest != null || dependencies.isSignedIn()) Config.Main() else Config.Auth()
            if (stack.active.configuration == Config.Onboarding) navigation.replaceAll(next)
        }
    }

    private fun rebuildMain(message: String?) {
        val main = (stack.active.instance as? Child.Main)?.component ?: return
        val shown = stack.active.configuration as Config.Main
        notice = message
        navigation.replaceAll(Config.Main(visit = shown.visit + 1, place = main.place))
    }

    private fun signedOut(problem: String?) {
        dependencies.onSessionEnded()
        if (guest == null) {
            navigation.replaceAll(Config.Auth(problem))
            return
        }
        scope.launch {
            session.set(false)
            guest.signedOut()
            rebuildMain(problem)
        }
    }

    private fun signedIn() {
        session.set(true)
        scope.launch { guest?.signedIn() }
    }

    private fun child(config: Config, childContext: ComponentContext): Child = when (config) {
        Config.Splash -> Child.Splash
        Config.Onboarding -> Child.Onboarding(
            OnboardingComponent(
                componentContext = childContext,
                pages = dependencies.onboarding.pages,
                finish = ::finishOnboarding,
            ),
        )
        is Config.Auth -> Child.Auth(
            AuthComponent(
                componentContext = childContext,
                message = config.message,
                dependencies = dependencies.auth,
                onSignedIn = { navigation.replaceAll(Config.Main()) },
                context = context,
            ),
        )
        is Config.Main -> mainChild(config, childContext)
    }

    private fun mainChild(config: Config.Main, childContext: ComponentContext): Child {
        syncWhileInUse(childContext)
        val message = notice.also { notice = null }
        return Child.Main(
            MainComponent(
                componentContext = childContext,
                dependencies = dependencies.main,
                isOnline = dependencies.isOnline,
                onSignedOut = ::signedOut,
                context = context,
                sessionLink = MainComponent.SessionLink(session, ::signedIn),
                start = MainComponent.Start(config.place, message),
            ),
        )
    }

    /**
     * Asks for a sync each time the app is in front with a connection and a session, which covers
     * signing in, opening the app, returning to it and coming back online.
     */
    private fun syncWhileInUse(main: ComponentContext) {
        val isInFront = MutableStateFlow(false)
        main.lifecycle.doOnStart { isInFront.value = true }
        main.lifecycle.doOnStop { isInFront.value = false }
        main.scope(context).launch {
            combine(isInFront, dependencies.isOnline, session.isSignedIn) { inFront, online, signedIn ->
                inFront && online && signedIn
            }
                .distinctUntilChanged()
                .filter { it }
                .collect { dependencies.requestSync() }
        }
    }
}
