package id.startapp.presentation.screens.login

import kotlin.test.assertFalse
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.application.usecases.auth.EnrolAtSignInUseCase
import id.startapp.application.usecases.auth.CompleteMfaLoginUseCase
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.application.usecases.auth.LoginUseCase
import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.words.Phrase
import id.startapp.presentation.words.Words
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoginViewModelTest {

    private val repository = FakeAuthRepository()

    // Unconfined, so every submit has finished by the time onIntent returns.
    private fun viewModel(message: String? = null) = LoginViewModel(
        login = LoginUseCase(repository),
        completeMfaLogin = CompleteMfaLoginUseCase(repository),
        enrol = EnrolAtSignInUseCase(repository),
        initialMessage = message,
        context = Dispatchers.Unconfined,
    )

    /** What the screen shows in English for a part of the state; empty when there is nothing. */
    private fun LoginViewModel.english(part: LoginState.() -> Any?): String = when (val text = currentState.part()) {
        is Phrase -> Words.english(text)
        is String -> Words.english(text)
        else -> ""
    }

    private fun LoginViewModel.signIn(email: String = "me@example.com", password: String = "secret") {
        onIntent(LoginIntent.EmailChanged(email))
        onIntent(LoginIntent.PasswordChanged(password))
        onIntent(LoginIntent.Submit)
    }

    private fun LoginViewModel.send(code: String) {
        onIntent(LoginIntent.CodeChanged(code))
        onIntent(LoginIntent.Submit)
    }

    private fun atCodeStep(): LoginViewModel {
        repository.loginResult = Result.Success(LoginResult.TwoFactorRequired("m", 300))
        return viewModel().apply { signIn() }
    }

    private fun failing(error: NetworkError): LoginViewModel {
        repository.loginResult = Result.Error(error)
        return viewModel().apply { signIn() }
    }

    @Test
    fun `a correct password signs in and forgets it`() {
        val vm = viewModel().apply { signIn() }

        assertTrue(vm.currentState.isSignedIn)
        assertEquals("", vm.currentState.password)
    }

    @Test
    fun `a wrong password is reported`() {
        val vm = failing(NetworkError.Unauthorized("""{"error":"Invalid email or password"}"""))

        assertEquals("Invalid email or password", vm.english { message })
        assertEquals(false, vm.currentState.isSignedIn)
        assertEquals(false, vm.currentState.isSubmitting)
    }

    @Test
    fun `a missing field is reported on that field without a request`() {
        val vm = viewModel().apply { signIn(email = "nope") }

        assertNotNull(vm.currentState.emailError)
        assertNull(vm.currentState.message)
        assertEquals(0, repository.loginCallCount)

        vm.signIn(password = "")
        assertEquals("Password is required", vm.english { passwordError })
    }

    @Test
    fun `server field errors land on their field and the rest above the form`() {
        val vm = failing(
            NetworkError.ValidationError(mapOf("password" to "Too short", "general" to "Try again"))
        )

        assertEquals("Too short", vm.currentState.passwordError)
        assertEquals("Try again", vm.english { message })
    }

    @Test
    fun `a throttled sign-in shows the wait the server names`() {
        val vm = failing(NetworkError.TooManyRequests(retryAfterSeconds = 120))

        assertTrue(vm.english { message }.startsWith("Too many attempts. Try again in 2"))
    }

    @Test
    fun `a throttled sign-in without a wait shows what the server said`() {
        val vm = failing(NetworkError.TooManyRequests(1, "Too many attempts. Please try again later."))

        assertEquals("Too many attempts. Please try again later.", vm.english { message })
    }

    private fun atSetup(): LoginViewModel {
        repository.loginResult = Result.Success(LoginResult.TwoFactorSetupRequired("m", 600))
        return viewModel().apply { signIn() }
    }

    @Test
    fun `required enrolment is set up before signing in`() {
        val vm = atSetup()

        assertEquals(LoginStep.SetUpTwoFactor, vm.currentState.step)
        assertEquals("SECRETKEY", vm.currentState.setup?.secret)
        assertEquals("", vm.currentState.password)

        vm.send("123456")

        assertEquals(listOf("enrol m", "enrol-confirm m 123456"), repository.formCalls)
        assertEquals(LoginStep.BackupCodes, vm.currentState.step)
        assertEquals(listOf("backup-1", "backup-2"), vm.currentState.backupCodes)
        assertNull(vm.currentState.setup)
        // Not before the codes are saved: signing in leaves this screen.
        assertFalse(vm.currentState.isSignedIn)

        vm.onIntent(LoginIntent.FinishSetup)

        assertTrue(vm.currentState.isSignedIn)
        assertTrue(vm.currentState.backupCodes.isEmpty())
    }

    @Test
    fun `an enrolment code that cannot be right is not sent`() {
        val vm = atSetup()

        vm.send("12")

        assertEquals("error.code_six_digits", vm.currentState.codeError)
        assertEquals(listOf("enrol m"), repository.formCalls)
    }

    @Test
    fun `a refused enrolment code is said on the field`() {
        val vm = atSetup()
        repository.confirmEnrolmentResult =
            Result.Error(NetworkError.ValidationError(mapOf("general" to "the code is not valid")))

        vm.send("123456")

        assertEquals(LoginStep.SetUpTwoFactor, vm.currentState.step)
        assertEquals("two_factor.code_refused", vm.currentState.codeError)
    }

    @Test
    fun `an enrolment that took too long starts over at the password`() {
        val vm = atSetup()
        repository.confirmEnrolmentResult = Result.Error(NetworkError.Unauthorized())

        vm.send("123456")

        assertEquals(LoginStep.Password, vm.currentState.step)
        assertEquals(Phrase("login.step_expired"), vm.currentState.message)
        assertNull(vm.currentState.setup)
    }

    @Test
    fun `an enrolment that could not be started can be tried again`() {
        repository.startEnrolmentResult = Result.Error(NetworkError.ConnectivityError())
        val vm = atSetup()
        assertEquals(LoginStep.SetUpTwoFactor, vm.currentState.step)
        assertNull(vm.currentState.setup)

        repository.startEnrolmentResult = Result.Success(TwoFactorSetup("SECRETKEY", "otpauth://totp/x"))
        vm.onIntent(LoginIntent.Submit)

        assertEquals("SECRETKEY", vm.currentState.setup?.secret)
        assertNull(vm.currentState.message)
    }

    @Test
    fun `leaving the setup drops the secret`() {
        val vm = atSetup()

        vm.onIntent(LoginIntent.BackToPassword)

        assertEquals(LoginStep.Password, vm.currentState.step)
        assertNull(vm.currentState.setup)
    }

    @Test
    fun `the state prints neither the secret nor the backup codes`() {
        val vm = atSetup()
        assertFalse("SECRETKEY" in vm.currentState.toString())

        vm.send("123456")

        assertFalse("backup-1" in vm.currentState.toString())
    }

    @Test
    fun `an ended session is explained`() {
        assertEquals(Phrase("session.expired"), viewModel("session.expired").currentState.message)
    }

    @Test
    fun `an account with two factors signs in with a code`() {
        val vm = atCodeStep()
        assertEquals(LoginStep.Code, vm.currentState.step)
        assertEquals("", vm.currentState.password)

        vm.send(" 123456 ")

        assertEquals("m" to SecondFactor.AuthenticatorCode("123456"), repository.mfaAttempts.single())
        assertTrue(vm.currentState.isSignedIn)
    }

    @Test
    fun `a backup code can be used instead`() {
        val vm = atCodeStep()
        vm.onIntent(LoginIntent.ToggleBackupCode)

        vm.send("abcd-efgh")

        assertEquals(SecondFactor.BackupCode("abcd-efgh"), repository.mfaAttempts.single().second)
        assertTrue(vm.currentState.isSignedIn)
    }

    @Test
    fun `a malformed code is not sent`() {
        val vm = atCodeStep()

        vm.send("12ab")

        assertEquals("Enter the 6-digit code", vm.english { codeError })
        assertTrue(repository.mfaAttempts.isEmpty())
    }

    @Test
    fun `a refused code stays on the code step`() {
        val vm = atCodeStep()
        repository.mfaResult =
            Result.Error(NetworkError.ValidationError(mapOf("general" to "the code is not valid")))

        vm.send("000000")

        assertEquals("the code is not valid", vm.currentState.codeError)
        assertEquals(LoginStep.Code, vm.currentState.step)
    }

    @Test
    fun `an expired second step goes back to the password`() {
        val vm = atCodeStep()
        repository.mfaResult = Result.Error(NetworkError.Unauthorized("""{"error":"challenge"}"""))

        vm.send("123456")

        assertEquals(LoginStep.Password, vm.currentState.step)
        assertEquals("me@example.com", vm.currentState.email)
        assertTrue(vm.english { message }.contains("expired"))

        // The dead token is gone: the next submit is a password sign-in again.
        vm.signIn()
        assertEquals(1, repository.mfaAttempts.size)
        assertEquals(2, repository.loginCallCount)
    }
}
