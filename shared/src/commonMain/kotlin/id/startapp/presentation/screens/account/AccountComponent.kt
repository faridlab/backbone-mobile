package id.startapp.presentation.screens.account

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.active
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.pop
import com.arkivanov.decompose.router.stack.pushNew
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.instancekeeper.getOrCreate
import com.arkivanov.essenty.lifecycle.doOnStart
import id.startapp.domain.auth.entity.User
import id.startapp.presentation.navigation.AppNavigator
import id.startapp.presentation.navigation.popOnBack
import id.startapp.presentation.appearance.Appearance
import id.startapp.presentation.appearance.ThemeMode
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.screens.main.MainViewModel
import id.startapp.presentation.shell.AppShell
import id.startapp.presentation.shell.ProfileRow
import id.startapp.presentation.util.scope
import id.startapp.presentation.words.Language
import id.startapp.presentation.words.Words
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

private const val SYNC_KEY = "sync"

/** What the Account tab needs from the rest of the app, apart from signing out. */
class AccountDependencies(
    /** The product's profile rows, settings, links and switches, and the app's name. */
    val shell: AppShell,
    val words: Words,
    val appearance: Appearance,
    val syncViewModel: () -> SyncViewModel,
    val changePasswordViewModel: () -> ChangePasswordViewModel,
    /** Null when the product does not say where the service has two-factor sign-in. */
    val twoFactorViewModel: (() -> TwoFactorViewModel)?,
    val version: String,
)

/**
 * The Account tab: its list and, on top of it, a settings screen that was opened from it.
 *
 * [main] holds who is signed in and which settings they may open. [viewModel] signs out; Main owns
 * it, so that a sign-out is finished also when the tab is no longer showing.
 */
class AccountComponent(
    componentContext: ComponentContext,
    val main: MainViewModel,
    val viewModel: AccountViewModel,
    val dependencies: AccountDependencies,
    private val navigator: AppNavigator,
    context: CoroutineContext,
) : ComponentContext by componentContext {

    @Serializable
    sealed interface Config {
        @Serializable
        data object Overview : Config

        @Serializable
        data object ChangePassword : Config

        @Serializable
        data object TwoFactor : Config

        /** A settings item of the product's, by its id. */
        @Serializable
        data class Section(val id: String) : Config
    }

    sealed interface Child {
        data object Overview : Child

        /** The product's content, in place of the overview. */
        class Custom(val content: ScreenContent) : Child
        class Section(val content: ScreenContent) : Child
        class ChangePassword(val viewModel: ChangePasswordViewModel) : Child
        class TwoFactor(val viewModel: TwoFactorViewModel) : Child

        /** A restored screen that an update of the app removed; closed at once. */
        data object Removed : Child
    }

    val offersTwoFactor = dependencies.twoFactorViewModel != null

    val sync: SyncViewModel = instanceKeeper.getOrCreate(SYNC_KEY) { dependencies.syncViewModel() }

    private val navigation = StackNavigation<Config>()
    private val scope = scope(context)

    val stack: Value<ChildStack<Config, Child>> = childStack(
        source = navigation,
        serializer = Config.serializer(),
        initialConfiguration = Config.Overview,
        childFactory = ::child,
    )

    init {
        backHandler.popOnBack(stack, ::close)
        lifecycle.doOnStart { sync.onIntent(SyncIntent.Refresh) }
        scope.launch {
            val state = main.state.first { !it.isLoading }
            // A restored screen that the user may no longer see, or that an update removed.
            val shown = stack.active.configuration
            val offered = state.settings.flatMap { it.items }
            val isGone = shown is Config.Section && offered.none { it.id == shown.id }
            if (isGone || (shown == Config.TwoFactor && !offersTwoFactor)) close()
        }
    }

    fun open(itemId: String) {
        navigation.pushNew(Config.Section(itemId))
    }

    fun openChangePassword() {
        navigation.pushNew(Config.ChangePassword)
    }

    fun signIn() {
        navigator.signIn()
    }

    fun openTwoFactor() {
        if (offersTwoFactor) navigation.pushNew(Config.TwoFactor)
    }

    fun close() {
        navigation.pop()
    }

    fun profileRows(user: User): List<ProfileRow> = dependencies.shell.account.profileRows(user)

    fun chooseAppearance(mode: ThemeMode) {
        scope.launch { dependencies.appearance.choose(mode) }
    }

    fun chooseLanguage(language: Language?) {
        scope.launch { dependencies.words.choose(language) }
    }

    private fun child(config: Config, childContext: ComponentContext): Child = when (config) {
        Config.Overview -> dependencies.shell.account.screen
            ?.let { Child.Custom(it.open(childContext, accountActions(this, navigator, scope))) }
            ?: Child.Overview
        Config.ChangePassword -> Child.ChangePassword(
            childContext.instanceKeeper.getOrCreate { dependencies.changePasswordViewModel() },
        )
        Config.TwoFactor -> twoFactor(childContext)
        is Config.Section -> section(config.id, childContext)
    }

    private fun twoFactor(childContext: ComponentContext): Child {
        val create = dependencies.twoFactorViewModel ?: return Child.Removed
        return Child.TwoFactor(childContext.instanceKeeper.getOrCreate { create() })
    }

    private fun section(id: String, childContext: ComponentContext): Child {
        val item = dependencies.shell.account.settings.flatMap { it.items }.find { it.id == id } ?: return Child.Removed
        return Child.Section(
            item.screen.open(
                componentContext = childContext,
                id = id,
                permissions = { main.currentState.permissions },
                onClose = ::close,
                navigator = navigator,
            ),
        )
    }
}
