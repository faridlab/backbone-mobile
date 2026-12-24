package id.startapp.presentation.screens.auth

import id.startapp.application.usecases.auth.RegisterUseCase
import id.startapp.application.usecases.auth.RequestPasswordResetUseCase
import id.startapp.application.usecases.auth.ResetPasswordUseCase
import id.startapp.application.usecases.auth.VerifyEmailUseCase
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.viewmodel.BaseViewModel
import id.startapp.presentation.viewmodel.UiEffect
import id.startapp.presentation.viewmodel.UiIntent
import id.startapp.presentation.viewmodel.UiState
import id.startapp.presentation.words.Phrase
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Digits in the codes the server emails. */
private const val CODE_LENGTH = 6

/** The forms reached from Login. Each shows the fields it needs and sends one request. */
enum class AuthForm { Register, VerifyEmail, ForgotPassword, ResetPassword }

class AuthFormUseCases(
    val register: RegisterUseCase,
    val verifyEmail: VerifyEmailUseCase,
    val requestPasswordReset: RequestPasswordResetUseCase,
    val resetPassword: ResetPasswordUseCase,
)

data class AuthFormState(
    val email: String = "",
    val code: String = "",
    val password: String = "",
    val confirmation: String = "",
    /** Field errors are keys of the words table or the server's own message. */
    val emailError: String? = null,
    val codeError: String? = null,
    val passwordError: String? = null,
    val confirmationError: String? = null,
    /** A message that belongs to no field. */
    val message: Phrase? = null,
    val isSubmitting: Boolean = false,
    /** The server accepted the form. */
    val isDone: Boolean = false,
) : UiState {
    // The default would print the password and the code.
    override fun toString(): String = "AuthFormState(isSubmitting=$isSubmitting, isDone=$isDone)"
}

sealed interface AuthFormIntent : UiIntent {
    data class EmailChanged(val value: String) : AuthFormIntent
    data class CodeChanged(val value: String) : AuthFormIntent
    data class PasswordChanged(val value: String) : AuthFormIntent
    data class ConfirmationChanged(val value: String) : AuthFormIntent
    data object Submit : AuthFormIntent
}

sealed interface AuthFormEffect : UiEffect

/** One of the [AuthForm]s. What was typed stays after a refusal; secrets are dropped on success. */
class AuthFormViewModel(
    val form: AuthForm,
    initialEmail: String,
    private val useCases: AuthFormUseCases,
    private val context: CoroutineContext = Dispatchers.Main.immediate,
) : BaseViewModel<AuthFormState, AuthFormIntent, AuthFormEffect>() {

    // Not through initialState(): the base class asks for it before this class has its properties.
    init {
        setState { copy(email = initialEmail) }
    }

    override fun initialState() = AuthFormState()

    override fun handleIntent(intent: AuthFormIntent) {
        if (currentState.isSubmitting || currentState.isDone) return
        when (intent) {
            is AuthFormIntent.EmailChanged -> setState { copy(email = intent.value, emailError = null) }
            is AuthFormIntent.CodeChanged -> setState {
                copy(code = intent.value.filter { it in '0'..'9' }.take(CODE_LENGTH), codeError = null)
            }
            is AuthFormIntent.PasswordChanged ->
                setState { copy(password = intent.value, passwordError = null) }
            is AuthFormIntent.ConfirmationChanged ->
                setState { copy(confirmation = intent.value, confirmationError = null) }
            AuthFormIntent.Submit -> submit()
        }
    }

    private fun submit() {
        setState {
            copy(
                email = email.trim(),
                emailError = null,
                codeError = null,
                passwordError = null,
                confirmationError = null,
                message = null,
                isSubmitting = true,
            )
        }
        viewModelScope.launch(context) {
            when (val result = send(currentState)) {
                is Result.Success -> setState {
                    copy(code = "", password = "", confirmation = "", isSubmitting = false, isDone = true)
                }
                is Result.Error -> showError(result.error)
            }
        }
    }

    private suspend fun send(state: AuthFormState): Result<Any> = with(state) {
        when (form) {
            AuthForm.Register -> useCases.register(email, password, confirmation)
            AuthForm.VerifyEmail -> useCases.verifyEmail(email, code)
            AuthForm.ForgotPassword -> useCases.requestPasswordReset(email)
            AuthForm.ResetPassword -> useCases.resetPassword(email, code, password, confirmation)
        }
    }

    private fun showError(error: NetworkError) {
        setState { copy(isSubmitting = false) }
        if (error !is NetworkError.ValidationError) {
            setState { copy(message = error.formMessage()) }
            return
        }
        val errors = error.errors.toMutableMap()
        val email = errors.remove("email")
        // The use cases name the code after what they call it.
        val code = errors.remove("otp") ?: errors.remove("token")
        val password = errors.remove("password")
        val confirmation = errors.remove("confirmPassword")
        val rest = errors.values.joinToString("\n")
        setState {
            copy(
                emailError = email,
                codeError = code,
                passwordError = password,
                confirmationError = confirmation,
                message = rest.ifEmpty { null }?.let { Phrase(it) },
            )
        }
    }
}
