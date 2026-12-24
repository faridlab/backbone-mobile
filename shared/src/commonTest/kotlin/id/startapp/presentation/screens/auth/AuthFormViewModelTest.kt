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
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class AuthFormViewModelTest {

    private val repository = FakeAuthRepository()

    // Unconfined, so every submit has finished by the time onIntent returns.
    private fun viewModel(form: AuthForm, email: String = "") =
        AuthFormViewModel(form, email, repository.useCases(), context = Dispatchers.Unconfined)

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

    private fun AuthFormViewModel.resend() = apply { onIntent(AuthFormIntent.ResendCode) }

    @Test
    fun `a new code can be asked for and the old one is forgotten`() {
        val vm = viewModel(AuthForm.VerifyEmail).fill(email = " me@example.com ").resend()

        assertEquals(listOf("resend me@example.com"), repository.formCalls)
        assertEquals("", vm.currentState.code)
        assertEquals("me@example.com", vm.currentState.email)
        assertTrue(english(vm.currentState.notice).startsWith("If this email still has to be verified"))
        assertFalse(vm.currentState.isDone)
        assertFalse(vm.currentState.isBusy)
    }

    @Test
    fun `another code has to wait as long as the server makes it`() = runTest {
        val vm = AuthFormViewModel(
            form = AuthForm.VerifyEmail,
            initialEmail = "me@example.com",
            useCases = repository.useCases(),
            codeSent = true,
            context = StandardTestDispatcher(testScheduler),
        )
        runCurrent()
        assertEquals(120, vm.currentState.resendWait)
        vm.resend()
        advanceTimeBy(119.seconds)
        runCurrent()
        assertEquals(1, vm.currentState.resendWait)
        vm.resend()
        runCurrent()
        assertEquals(emptyList(), repository.formCalls)

        advanceTimeBy(1.seconds)
        runCurrent()
        vm.resend()
        runCurrent()
        assertEquals(listOf("resend me@example.com"), repository.formCalls)
        assertEquals(120, vm.currentState.resendWait)
        vm.clear()
    }

    @Test
    fun `the wait shown is never shorter than the real one`() {
        val shown = listOf(120, 119, 61, 60, 59, 1).map { AuthFormState(resendWait = it).shownWait }

        assertEquals(listOf(120L, 120L, 120L, 60L, 59L, 1L), shown)
    }

    @Test
    fun `a code that could not be sent says why and can be asked for again`() {
        repository.resendVerificationResult = Result.Error(NetworkError.ConnectivityError(RuntimeException()))

        val vm = viewModel(AuthForm.VerifyEmail).fill().resend()

        assertEquals("Please check your connection and try again.", english(vm.currentState.message))
        assertNull(vm.currentState.notice)
        assertEquals(0, vm.currentState.resendWait)
        assertEquals("123456", vm.currentState.code)
    }

    @Test
    fun `no code is asked for without a valid email`() {
        val vm = viewModel(AuthForm.VerifyEmail).fill(email = "").resend()
        assertEquals("Email is required", english(vm.currentState.emailError))

        vm.fill(email = "nope").resend()
        assertEquals("Invalid email format", english(vm.currentState.emailError))
        assertEquals(emptyList(), repository.formCalls)
    }

    @Test
    fun `nothing else is sent while a code is asked for`() {
        repository.gate = CompletableDeferred()

        viewModel(AuthForm.VerifyEmail).fill().resend().submit().resend()

        assertEquals(listOf("resend me@example.com"), repository.formCalls)
    }

    @Test
    fun `what the server says about a code is shown on the code in the person's language`() {
        for ((said, shown) in mapOf(
            "Invalid verification code" to "This code is not right. Use the newest one we emailed you.",
            "Verification code has expired. Please request a new one." to "This code has expired. Ask for a new one.",
            "Too many attempts. Please request a new verification code." to "Too many wrong tries. Ask for a new code.",
        )) {
            repository.verifyEmailResult = Result.Error(NetworkError.ValidationError(mapOf("general" to said)))
            val vm = viewModel(AuthForm.VerifyEmail).fill().submit()

            assertEquals(shown, english(vm.currentState.codeError))
            assertNull(vm.currentState.message)
        }
    }
}
