package id.startapp.presentation.screens.auth

import androidx.compose.runtime.Composable
import id.startapp.application.usecases.auth.EnrolAtSignInUseCase
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.resume
import com.arkivanov.essenty.statekeeper.SerializableContainer
import com.arkivanov.essenty.statekeeper.StateKeeperDispatcher
import id.startapp.application.usecases.auth.CompleteMfaLoginUseCase
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.application.usecases.auth.useCases
import id.startapp.application.usecases.auth.LoginUseCase
import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.types.Result
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.screens.login.LoginIntent
import id.startapp.presentation.screens.login.LoginViewModel
import id.startapp.presentation.shell.AuthOptions
import id.startapp.presentation.words.Phrase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json

class AuthComponentTest {

    private val repository = FakeAuthRepository()

    private val all = AuthOptions(register = true)

    private fun component(
        options: AuthOptions,
        stateKeeper: StateKeeperDispatcher = StateKeeperDispatcher(),
        signIn: SignInOpener? = null,
    ): AuthComponent {
        val lifecycle = LifecycleRegistry()
        val component = AuthComponent(
            componentContext = DefaultComponentContext(lifecycle, stateKeeper = stateKeeper),
            message = null,
            dependencies = AuthDependencies(
                options = options,
                loginViewModel = { message ->
                    LoginViewModel(
                        LoginUseCase(repository),
                        CompleteMfaLoginUseCase(repository),
                        EnrolAtSignInUseCase(repository),
                        message,
                        Dispatchers.Unconfined,
                    )
                },
                formViewModel = { form, email, codeSent ->
                    AuthFormViewModel(form, email, repository.useCases(), codeSent, Dispatchers.Unconfined)
                },
                signIn = signIn,
            ),
            onSignedIn = {},
            context = Dispatchers.Unconfined,
        )
        lifecycle.resume()
        return component
    }

    private val AuthComponent.child get() = stack.value.active.instance

    private val AuthComponent.login get() = assertIs<AuthComponent.Child.Login>(child)

    private val AuthComponent.form get() = assertIs<AuthComponent.Child.Form>(child)

    private fun AuthFormViewModel.send(password: String = "abcdefg1") {
        onIntent(AuthFormIntent.EmailChanged("me@example.com"))
        onIntent(AuthFormIntent.CodeChanged("123456"))
        onIntent(AuthFormIntent.PasswordChanged(password))
        onIntent(AuthFormIntent.ConfirmationChanged(password))
        onIntent(AuthFormIntent.Submit)
    }

    private val requests = mutableListOf<SignInRequest>()

    private val own = SignInOpener { _, request ->
        requests += request
        object : ScreenContent {
            @Composable
            override fun Content() = Unit
        }
    }

    @Test
    fun `a product's sign-in screen takes Login's place and opens the other screens`() {
        val auth = component(AuthOptions(), signIn = own)

        assertIs<AuthComponent.Child.Custom>(auth.child)
        val first = requests.single()
        assertNull(first.pending)
        assertNull(first.onCancel)
        assertNull(first.links.register)

        first.links.forgotPassword!!("me@example.com")
        auth.form.viewModel.send()
        auth.form.viewModel.send()

        assertIs<AuthComponent.Child.Custom>(auth.child)
        assertEquals("auth.password_reset_done", requests.last().notice)
        assertEquals("me@example.com", requests.last().email)
    }

    @Test
    fun `by default Login offers password reset only`() {
        val links = component(AuthOptions()).login.links

        assertNotNull(links.forgotPassword)
        assertNull(links.register)
        assertNull(links.verifyEmail)
    }

    @Test
    fun `a screen switched off has no link`() {
        val links = component(AuthOptions(passwordReset = false)).login.links

        assertNull(links.forgotPassword)
    }

    @Test
    fun `forgot password leads to the code and then to Login`() {
        val auth = component(all)

        auth.login.links.forgotPassword!!("me@example.com")
        assertEquals(AuthForm.ForgotPassword, auth.form.viewModel.form)
        assertEquals("me@example.com", auth.form.viewModel.currentState.email)

        auth.form.viewModel.send()
        assertEquals(AuthForm.ResetPassword, auth.form.viewModel.form)

        auth.form.viewModel.send()
        assertEquals(Phrase("auth.password_reset_done"), auth.login.viewModel.currentState.notice)
        assertEquals("me@example.com", auth.login.viewModel.currentState.email)
        assertEquals(1, auth.stack.value.items.size)
    }

    @Test
    fun `sign-up leads to verification and then to Login`() {
        val auth = component(all)

        auth.login.links.register!!("")
        auth.form.viewModel.send()
        assertEquals(AuthForm.VerifyEmail, auth.form.viewModel.form)
        assertEquals("me@example.com", auth.form.viewModel.currentState.email)
        // The sign-up emailed a code, so another has to wait.
        assertTrue(auth.form.viewModel.currentState.resendWait > 0)

        auth.form.viewModel.send()
        assertEquals(Phrase("auth.email_verified"), auth.login.viewModel.currentState.notice)
        assertEquals(1, auth.stack.value.items.size)
    }

    private fun AuthComponent.signInUnverified() {
        repository.loginResult = Result.Success(LoginResult.EmailNotVerified)
        login.viewModel.onIntent(LoginIntent.EmailChanged(" me@example.com "))
        login.viewModel.onIntent(LoginIntent.PasswordChanged("abcdefg1"))
        login.viewModel.onIntent(LoginIntent.Submit)
    }

    @Test
    fun `signing in with an unverified email leads to verification also without sign-up`() {
        val auth = component(AuthOptions(register = false))

        auth.signInUnverified()
        assertEquals(AuthForm.VerifyEmail, auth.form.viewModel.form)
        assertEquals("me@example.com", auth.form.viewModel.currentState.email)
        assertEquals("auth.verify.intro_sign_in", auth.form.intro)
        assertEquals(0, auth.form.viewModel.currentState.resendWait)

        auth.form.viewModel.send()
        assertEquals(Phrase("auth.email_verified"), auth.login.viewModel.currentState.notice)
        assertEquals("", auth.login.viewModel.currentState.password)
    }

    @Test
    fun `going back from verification stays on Login until the next sign-in`() {
        val auth = component(all)
        auth.signInUnverified()

        auth.form.back()
        assertFalse(auth.login.viewModel.currentState.needsVerification)

        auth.signInUnverified()
        assertEquals(AuthForm.VerifyEmail, auth.form.viewModel.form)
    }

    @Test
    fun `the notice goes once Login is used`() {
        val auth = component(all)
        auth.login.links.verifyEmail!!("me@example.com")
        auth.form.viewModel.send()

        auth.login.viewModel.onIntent(LoginIntent.PasswordChanged("abcdefg1"))
        auth.login.viewModel.onIntent(LoginIntent.Submit)

        assertNull(auth.login.viewModel.currentState.notice)
    }

    @Test
    fun `tapping a link twice opens one screen and Back returns to Login`() {
        val auth = component(all)
        val open = auth.login.links.forgotPassword!!

        open("")
        open("")
        assertEquals(2, auth.stack.value.items.size)

        auth.form.back()
        assertTrue(auth.child is AuthComponent.Child.Login)
    }

    @Test
    fun `the saved state holds the email but no password or code`() {
        val stateKeeper = StateKeeperDispatcher()
        val auth = component(all, stateKeeper)
        auth.login.viewModel.onIntent(LoginIntent.PasswordChanged("loginSecret1"))
        auth.login.links.forgotPassword!!("me@example.com")
        auth.form.viewModel.send()
        auth.form.viewModel.onIntent(AuthFormIntent.CodeChanged("987654"))
        auth.form.viewModel.onIntent(AuthFormIntent.PasswordChanged("resetSecret1"))

        val saved = Json.encodeToString(SerializableContainer.serializer(), stateKeeper.save())
        val restored = component(all, StateKeeperDispatcher(Json.decodeFromString(SerializableContainer.serializer(), saved)))

        assertEquals("me@example.com", restored.form.viewModel.currentState.email)
        assertEquals("", restored.form.viewModel.currentState.password)
        assertEquals("", restored.form.viewModel.currentState.code)
        // The container is encoded, so look in what was put into it.
        val configs = restored.stack.value.items.joinToString { it.configuration.toString() }
        assertFalse("Secret1" in configs || "987654" in configs, configs)
    }

    @Test
    fun `a saved screen that has since been switched off is not opened`() {
        val stateKeeper = StateKeeperDispatcher()
        component(all, stateKeeper).login.links.register!!("")
        val saved = stateKeeper.save()

        val restored = component(AuthOptions(), StateKeeperDispatcher(saved))

        assertTrue(restored.child is AuthComponent.Child.Login)
        assertEquals(1, restored.stack.value.items.size)
    }
}
