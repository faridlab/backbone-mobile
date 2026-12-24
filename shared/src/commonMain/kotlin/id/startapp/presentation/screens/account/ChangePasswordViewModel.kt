package id.startapp.presentation.screens.account

import id.startapp.application.usecases.auth.ChangePasswordUseCase
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.screens.auth.formMessage
import id.startapp.presentation.viewmodel.BaseViewModel
import id.startapp.presentation.viewmodel.UiEffect
import id.startapp.presentation.viewmodel.UiIntent
import id.startapp.presentation.viewmodel.UiState
import id.startapp.presentation.words.Phrase
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** What the server answers to a wrong current password; it names no field. */
private const val SERVER_WRONG_CURRENT = "Current password is incorrect"

data class ChangePasswordState(
    val current: String = "",
    val password: String = "",
    val confirmation: String = "",
    /** Field errors are keys of the words table. */
    val currentError: String? = null,
    val passwordError: String? = null,
    val confirmationError: String? = null,
    /** A message that belongs to no field. */
    val message: Phrase? = null,
    val isSubmitting: Boolean = false,
    val isDone: Boolean = false,
) : UiState {
    // The default would print the passwords.
    override fun toString(): String = "ChangePasswordState(isSubmitting=$isSubmitting, isDone=$isDone)"
}

sealed interface ChangePasswordIntent : UiIntent {
    data class CurrentChanged(val value: String) : ChangePasswordIntent
    data class PasswordChanged(val value: String) : ChangePasswordIntent
    data class ConfirmationChanged(val value: String) : ChangePasswordIntent
    data object Submit : ChangePasswordIntent
}

sealed interface ChangePasswordEffect : UiEffect

/** What was typed stays after a refusal and is dropped on success. */
class ChangePasswordViewModel(
    private val changePassword: ChangePasswordUseCase,
    private val context: CoroutineContext = Dispatchers.Main.immediate,
) : BaseViewModel<ChangePasswordState, ChangePasswordIntent, ChangePasswordEffect>() {

    override fun initialState() = ChangePasswordState()

    override fun handleIntent(intent: ChangePasswordIntent) {
        if (currentState.isSubmitting || currentState.isDone) return
        when (intent) {
            is ChangePasswordIntent.CurrentChanged ->
                setState { copy(current = intent.value, currentError = null) }
            is ChangePasswordIntent.PasswordChanged ->
                setState { copy(password = intent.value, passwordError = null) }
            is ChangePasswordIntent.ConfirmationChanged ->
                setState { copy(confirmation = intent.value, confirmationError = null) }
            ChangePasswordIntent.Submit -> submit()
        }
    }

    private fun submit() {
        setState {
            copy(
                currentError = null,
                passwordError = null,
                confirmationError = null,
                message = null,
                isSubmitting = true,
            )
        }
        viewModelScope.launch(context) {
            val typed = currentState
            when (val result = changePassword(typed.current, typed.password, typed.confirmation)) {
                is Result.Success -> setState { ChangePasswordState(isDone = true) }
                is Result.Error -> showError(result.error)
            }
        }
    }

    private fun showError(error: NetworkError) {
        setState { copy(isSubmitting = false) }
        when (error) {
            is NetworkError.ValidationError -> setState {
                val rest = error.errors - setOf("currentPassword", "password", "confirmPassword")
                val wrongCurrent = SERVER_WRONG_CURRENT in rest.values
                copy(
                    currentError = error.errors["currentPassword"]
                        ?: "security.password.wrong_current".takeIf { wrongCurrent },
                    passwordError = error.errors["password"],
                    confirmationError = error.errors["confirmPassword"],
                    message = rest.values.filterNot { it == SERVER_WRONG_CURRENT }
                        .joinToString("\n").ifEmpty { null }?.let { Phrase(it) },
                )
            }
            // The server did not accept this session's token. Only a refused refresh ends the
            // session here, so this says no more than that the request was not accepted.
            is NetworkError.Unauthorized -> setState { copy(message = Phrase("security.password.unconfirmed")) }
            else -> setState { copy(message = error.formMessage()) }
        }
    }
}
