package id.startapp.presentation.screens.account

import id.startapp.application.usecases.auth.ChangePasswordUseCase
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.words.Phrase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers

class ChangePasswordViewModelTest {

    private val repository = FakeAuthRepository()

    private val viewModel = ChangePasswordViewModel(ChangePasswordUseCase(repository), Dispatchers.Unconfined)

    private fun send(current: String = "oldSecret1", password: String = "newSecret1", again: String = password) {
        viewModel.onIntent(ChangePasswordIntent.CurrentChanged(current))
        viewModel.onIntent(ChangePasswordIntent.PasswordChanged(password))
        viewModel.onIntent(ChangePasswordIntent.ConfirmationChanged(again))
        viewModel.onIntent(ChangePasswordIntent.Submit)
    }

    @Test
    fun `a changed password is done and forgotten`() {
        send()

        assertEquals(listOf("change oldSecret1 newSecret1"), repository.formCalls)
        assertTrue(viewModel.currentState.isDone)
        assertEquals("", viewModel.currentState.current)
        assertEquals("", viewModel.currentState.password)
        assertEquals("", viewModel.currentState.confirmation)
    }

    @Test
    fun `what cannot be sent is said on its field`() {
        send(current = "")
        assertEquals("error.password_required", viewModel.currentState.currentError)

        send(password = "short")
        assertEquals("auth.error.password_short", viewModel.currentState.passwordError)

        send(again = "newSecret2")
        assertEquals("auth.error.password_mismatch", viewModel.currentState.confirmationError)

        assertTrue(repository.formCalls.isEmpty())
    }

    @Test
    fun `a wrong current password is an error of that field`() {
        repository.changePasswordResult =
            Result.Error(NetworkError.ValidationError(mapOf("general" to "Current password is incorrect")))

        send()

        assertEquals("security.password.wrong_current", viewModel.currentState.currentError)
        assertNull(viewModel.currentState.message)
        assertFalse(viewModel.currentState.isDone)
    }

    @Test
    fun `another refusal of the server is shown as sent`() {
        repository.changePasswordResult =
            Result.Error(NetworkError.ValidationError(mapOf("general" to "Password was used before")))

        send()

        assertEquals(Phrase("Password was used before"), viewModel.currentState.message)
    }

    @Test
    fun `a refused session is not said to have ended`() {
        repository.changePasswordResult = Result.Error(NetworkError.Unauthorized())

        send()

        assertEquals(Phrase("security.password.unconfirmed"), viewModel.currentState.message)
        assertFalse(viewModel.currentState.isDone)
    }

    @Test
    fun `a second press while sending changes nothing`() {
        repository.gate = CompletableDeferred()
        send()

        viewModel.onIntent(ChangePasswordIntent.Submit)

        assertEquals(1, repository.formCalls.size)
    }

    @Test
    fun `the state does not print a password`() {
        repository.gate = CompletableDeferred()
        send()

        assertFalse("Secret1" in viewModel.currentState.toString())
    }
}
