package id.startapp.presentation.screens.auth

import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.application.usecases.auth.useCases
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.words.Phrase
import id.startapp.presentation.words.Words
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers

class AuthFormViewModelTest {

    private val repository = FakeAuthRepository()

    // Unconfined, so every submit has finished by the time onIntent returns.
    private fun viewModel(form: AuthForm, email: String = "") =
        AuthFormViewModel(form, email, repository.useCases(), Dispatchers.Unconfined)

    private fun english(text: Any?): String = when (text) {
        is Phrase -> Words.english(text)
        is String -> Words.english(text)
        else -> ""
    }

    private fun AuthFormViewModel.fill(
        email: String = "me@example.com",
        code: String = "123456",
        password: String = "abcdefg1",
        confirmation: String = password,
    ) = apply {
        onIntent(AuthFormIntent.EmailChanged(email))
        onIntent(AuthFormIntent.CodeChanged(code))
        onIntent(AuthFormIntent.PasswordChanged(password))
        onIntent(AuthFormIntent.ConfirmationChanged(confirmation))
    }

    private fun AuthFormViewModel.submit() = apply { onIntent(AuthFormIntent.Submit) }

    @Test
    fun `each form sends its own request with a trimmed email`() {
        AuthForm.entries.forEach { form ->
            val vm = viewModel(form).fill(email = " me@example.com ").submit()

            assertTrue(vm.currentState.isDone, form.name)
            assertEquals("me@example.com", vm.currentState.email)
        }
        assertEquals(
            listOf("register me@example.com", "verify me@example.com 123456", "forgot me@example.com", "reset me@example.com 123456"),
            repository.formCalls,
        )
    }

    @Test
    fun `secrets are forgotten after success and never printed`() {
        val vm = viewModel(AuthForm.ResetPassword).fill()
        val filled = vm.currentState.toString()
        assertFalse("abcdefg1" in filled || "123456" in filled, filled)

        vm.submit()

        assertEquals("", vm.currentState.password)
        assertEquals("", vm.currentState.confirmation)
        assertEquals("", vm.currentState.code)
    }

    @Test
    fun `refusals made on the device land on their field and send nothing`() {
        val register = viewModel(AuthForm.Register).fill(email = "nope").submit()
        assertEquals("Invalid email format", english(register.currentState.emailError))

        register.fill(password = "short1").submit()
        assertEquals("Use at least 8 characters", english(register.currentState.passwordError))

        register.fill(confirmation = "abcdefg2").submit()
        assertEquals("Passwords do not match", english(register.currentState.confirmationError))

        val verify = viewModel(AuthForm.VerifyEmail).fill(code = "12").submit()
        assertEquals("Enter the 6-digit code", english(verify.currentState.codeError))

        val reset = viewModel(AuthForm.ResetPassword).fill(code = "").submit()
        assertEquals("Enter the 6-digit code", english(reset.currentState.codeError))

        assertEquals(emptyList(), repository.formCalls)
    }

    @Test
    fun `the code keeps digits only`() {
        val vm = viewModel(AuthForm.VerifyEmail).fill(code = " 123 456 7")

        assertEquals("123456", vm.currentState.code)
    }

    @Test
    fun `a server refusal is shown as sent and what was typed stays`() {
        repository.resetPasswordResult =
            Result.Error(NetworkError.ValidationError(mapOf("general" to "Invalid or expired reset code")))

        val vm = viewModel(AuthForm.ResetPassword).fill().submit()

        assertEquals("Invalid or expired reset code", english(vm.currentState.message))
        assertEquals("abcdefg1", vm.currentState.password)
        assertEquals("123456", vm.currentState.code)
        assertFalse(vm.currentState.isSubmitting)
        assertFalse(vm.currentState.isDone)
    }

    @Test
    fun `offline shows the connection message`() {
        repository.requestPasswordResetResult = Result.Error(NetworkError.ConnectivityError(RuntimeException()))

        val vm = viewModel(AuthForm.ForgotPassword).fill().submit()

        assertEquals("Please check your connection and try again.", english(vm.currentState.message))
    }

    @Test
    fun `a rate limit names the wait when the server does`() {
        repository.requestPasswordResetResult = Result.Error(NetworkError.TooManyRequests(120))

        val vm = viewModel(AuthForm.ForgotPassword).fill().submit()

        assertEquals("Too many attempts. Try again in 2 minutes.", english(vm.currentState.message))
    }

    @Test
    fun `a closed registration shows the server's reason`() {
        repository.registerResult =
            Result.Error(NetworkError.Forbidden("""{"error":"Registration is currently disabled"}"""))

        val vm = viewModel(AuthForm.Register).fill().submit()

        assertEquals("Registration is currently disabled", english(vm.currentState.message))
    }

    @Test
    fun `a second tap while sending sends nothing more`() {
        val gate = CompletableDeferred<Unit>()
        repository.gate = gate
        val vm = viewModel(AuthForm.ForgotPassword).fill().submit()
        assertTrue(vm.currentState.isSubmitting)

        vm.submit()
        vm.onIntent(AuthFormIntent.EmailChanged("other@example.com"))
        gate.complete(Unit)
        vm.submit()

        assertEquals(listOf("forgot me@example.com"), repository.formCalls)
        assertEquals("me@example.com", vm.currentState.email)
        assertNull(vm.currentState.message)
    }
}
