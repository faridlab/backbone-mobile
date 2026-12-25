package id.startapp.presentation.screens.auth

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.active
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.pop
import com.arkivanov.decompose.router.stack.pushNew
import com.arkivanov.decompose.router.stack.replaceAll
import com.arkivanov.decompose.router.stack.replaceCurrent
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.instancekeeper.getOrCreate
import com.arkivanov.essenty.statekeeper.SerializableContainer
import id.startapp.presentation.navigation.PendingAction
import id.startapp.presentation.navigation.popOnBack
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.screens.login.LoginIntent
import id.startapp.presentation.screens.login.LoginViewModel
import id.startapp.presentation.shell.AppShell
import id.startapp.presentation.shell.AuthOptions
import id.startapp.presentation.util.scope
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import org.koin.core.Koin

/** What the sign-in screens need from the rest of the app. */
class AuthDependencies(
    val options: AuthOptions,
    val loginViewModel: (message: String?) -> LoginViewModel,
    /** The product's sign-in screen; null shows Login. */
    val signIn: SignInOpener? = null,
    val formViewModel: (form: AuthForm, email: String, codeSent: Boolean) -> AuthFormViewModel,
)

fun authDependencies(koin: Koin) = AuthDependencies(
    options = koin.get<AppShell>().auth,
    loginViewModel = { message -> LoginViewModel(koin.get(), koin.get(), koin.get(), message) },
    formViewModel = { form, email, codeSent ->
        val useCases = AuthFormUseCases(koin.get(), koin.get(), koin.get(), koin.get(), koin.get())
        AuthFormViewModel(form, email, useCases, codeSent)
    },
    signIn = koin.get<AppShell>().signIn,
)

/** The links Login offers; null means the screen is switched off. Each takes the typed email. */
class LoginLinks(
    val forgotPassword: ((email: String) -> Unit)?,
    val register: ((email: String) -> Unit)?,
    val verifyEmail: ((email: String) -> Unit)?,
)

/**
 * The screens of someone who is not signed in, with the navigation between them.
 *
 * @param message why sign-in is showing, as a key of the words table
 * @param onCancel leaves sign-in without signing in; null where there is nothing to go back to
 * @param pending what waits for the session, shown by a product's sign-in screen
 */
class AuthComponent(
    componentContext: ComponentContext,
    message: String?,
    private val dependencies: AuthDependencies,
    private val onSignedIn: () -> Unit,
    private val context: CoroutineContext,
    val onCancel: (() -> Unit)? = null,
    private val pending: PendingAction? = null,
) : ComponentContext by componentContext {

    /** Saved with the app's state, so it must never hold a password, a code or a token. */
    @Serializable
    sealed interface Config {
        /** @property notice what was just done, as a key of the words table */
        @Serializable
        data class Login(
            val message: String? = null,
            val notice: String? = null,
            val email: String = "",
        ) : Config

        /**
         * @property codeSent a verification code was emailed just before this opened
         * @property intro replaces the form's own introduction, as a key of the words table
         */
        @Serializable
        data class Form(
            val form: AuthForm,
            val email: String,
            val codeSent: Boolean = false,
            val intro: String? = null,
        ) : Config
    }

    sealed interface Child {
        class Login(val viewModel: LoginViewModel, val links: LoginLinks) : Child

        /** @property back returns to Login */
        class Form(
            val viewModel: AuthFormViewModel,
            val back: () -> Unit,
            val intro: String?,
            val termsUrl: String?,
        ) : Child

        /** The product's screen, in place of Login. */
        class Custom(val content: ScreenContent) : Child
    }

    private val navigation = StackNavigation<Config>()
    private var reportedSignIn = false

    val stack: Value<ChildStack<Config, Child>> = childStack(
        source = navigation,
        saveStack = { SerializableContainer(it, ListSerializer(Config.serializer())) },
        // A screen may have been switched off since the state was saved.
        restoreStack = { saved -> saved.consume(ListSerializer(Config.serializer()))?.filter(::isOffered) },
        initialStack = { listOf(Config.Login(message)) },
        childFactory = ::child,
    )

    init {
        backHandler.popOnBack(stack, ::back)
    }

    /** One step back towards Login. */
    fun back() {
        navigation.pop()
    }

    private fun isOffered(config: Config): Boolean = when (config) {
        is Config.Login -> true
        is Config.Form -> isOffered(config.form)
    }

    private fun isOffered(form: AuthForm): Boolean = when (form) {
        AuthForm.Register -> dependencies.options.register
        // Also without sign-up: an account made elsewhere may still have to verify its email.
        AuthForm.VerifyEmail -> true
        AuthForm.ForgotPassword, AuthForm.ResetPassword -> dependencies.options.passwordReset
    }

    private fun child(config: Config, childContext: ComponentContext): Child = when (config) {
        is Config.Login -> dependencies.signIn?.let { custom(it, config, childContext) } ?: login(config, childContext)
        is Config.Form -> form(config, childContext)
    }

    private fun login(config: Config.Login, childContext: ComponentContext): Child {
        val viewModel = childContext.instanceKeeper.getOrCreate {
            dependencies.loginViewModel(config.message).apply { welcome(config.email, config.notice) }
        }
        childContext.scope(context).launch {
            viewModel.state.first { it.isSignedIn }
            onSignedIn()
        }
        childContext.scope(context).launch {
            viewModel.state.filter { it.needsVerification }.collect {
                viewModel.onIntent(LoginIntent.VerificationOpened)
                navigation.pushNew(
                    Config.Form(AuthForm.VerifyEmail, it.email, intro = "auth.verify.intro_sign_in")
                )
            }
        }
        return Child.Login(viewModel, links())
    }

    private fun custom(opener: SignInOpener, config: Config.Login, childContext: ComponentContext): Child {
        val request = SignInRequest(
            message = config.message,
            notice = config.notice,
            email = config.email,
            pending = pending,
            links = links(),
            onCancel = onCancel,
            // Once, however often the screen says it: what waits for the session runs on the first.
            onSignedIn = {
                if (!reportedSignIn) {
                    reportedSignIn = true
                    onSignedIn()
                }
            },
        )
        return Child.Custom(opener.open(childContext, request))
    }

    private fun links() = LoginLinks(
        forgotPassword = link(AuthForm.ForgotPassword),
        register = link(AuthForm.Register),
        verifyEmail = if (dependencies.options.register) link(AuthForm.VerifyEmail) else null,
    )

    private fun link(form: AuthForm): ((String) -> Unit)? {
        if (!isOffered(form)) return null
        // pushNew, so that a double tap opens one screen.
        return { email -> navigation.pushNew(Config.Form(form, email.trim())) }
    }

    private fun form(config: Config.Form, childContext: ComponentContext): Child {
        val viewModel = childContext.instanceKeeper.getOrCreate {
            dependencies.formViewModel(config.form, config.email, config.codeSent)
        }
        childContext.scope(context).launch {
            val done = viewModel.state.first { it.isDone }
            proceed(config.form, done.email)
        }
        return Child.Form(
            viewModel = viewModel,
            back = { navigation.pop() },
            intro = config.intro,
            termsUrl = dependencies.options.termsUrl,
        )
    }

    private fun proceed(from: AuthForm, email: String) {
        when (from) {
            AuthForm.Register ->
                navigation.replaceCurrent(Config.Form(AuthForm.VerifyEmail, email, codeSent = true))
            AuthForm.ForgotPassword -> navigation.replaceCurrent(Config.Form(AuthForm.ResetPassword, email))
            AuthForm.VerifyEmail -> returnToLogin(email, "auth.email_verified")
            AuthForm.ResetPassword -> returnToLogin(email, "auth.password_reset_done")
        }
    }

    private fun returnToLogin(email: String, notice: String) {
        navigation.replaceAll(Config.Login(notice = notice, email = email))
        // An equal configuration keeps its earlier screen, which is told again.
        (stack.active.instance as? Child.Login)?.viewModel?.welcome(email, notice)
    }
}
