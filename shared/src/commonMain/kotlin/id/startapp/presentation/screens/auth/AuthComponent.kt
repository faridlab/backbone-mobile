package id.startapp.presentation.screens.auth

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.instancekeeper.getOrCreate
import id.startapp.presentation.screens.login.LoginViewModel
import id.startapp.presentation.util.scope
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.koin.core.Koin

/** What the sign-in screens need from the rest of the app. */
class AuthDependencies(val loginViewModel: (message: String?) -> LoginViewModel)

fun authDependencies(koin: Koin) = AuthDependencies(
    loginViewModel = { message -> LoginViewModel(koin.get(), koin.get(), message) },
)

/**
 * The screens of someone who is not signed in, with the navigation between them.
 *
 * @param message why sign-in is showing, as a key of the words table
 */
class AuthComponent(
    componentContext: ComponentContext,
    message: String?,
    private val dependencies: AuthDependencies,
    private val onSignedIn: () -> Unit,
    private val context: CoroutineContext,
) : ComponentContext by componentContext {

    /** Saved with the app's state, so it must never hold a password, a code or a token. */
    @Serializable
    sealed interface Config {
        @Serializable
        data class Login(val message: String? = null) : Config
    }

    sealed interface Child {
        class Login(val viewModel: LoginViewModel) : Child
    }

    private val navigation = StackNavigation<Config>()

    val stack: Value<ChildStack<Config, Child>> = childStack(
        source = navigation,
        serializer = Config.serializer(),
        initialConfiguration = Config.Login(message),
        handleBackButton = true,
        childFactory = ::child,
    )

    private fun child(config: Config, childContext: ComponentContext): Child = when (config) {
        is Config.Login -> login(config, childContext)
    }

    private fun login(config: Config.Login, childContext: ComponentContext): Child {
        val viewModel = childContext.instanceKeeper.getOrCreate { dependencies.loginViewModel(config.message) }
        childContext.scope(context).launch {
            viewModel.state.first { it.isSignedIn }
            onSignedIn()
        }
        return Child.Login(viewModel)
    }
}
