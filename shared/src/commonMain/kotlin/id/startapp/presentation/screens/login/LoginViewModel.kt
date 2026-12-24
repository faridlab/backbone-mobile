package id.startapp.presentation.screens.login

import id.startapp.application.usecases.auth.CompleteMfaLoginUseCase
import id.startapp.application.usecases.auth.LoginUseCase
import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.parseApiErrorBody
import id.startapp.presentation.util.kindSentence
import id.startapp.presentation.util.sentence
import id.startapp.presentation.viewmodel.BaseViewModel
import id.startapp.presentation.viewmodel.UiEffect
import id.startapp.presentation.viewmodel.UiIntent
import id.startapp.presentation.viewmodel.UiState
import id.startapp.presentation.words.Phrase
import id.startapp.presentation.words.durationPhrase
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

enum class LoginStep { Password, Code }

data class LoginState(
    val step: LoginStep = LoginStep.Password,
    val email: String = "",
    val password: String = "",
    val code: String = "",
    val useBackupCode: Boolean = false,
    /** Field errors are keys of the words table or the server's own message. */
    val emailError: String? = null,
    val passwordError: String? = null,
    val codeError: String? = null,
    /** A message that belongs to no field. */
    val message: Phrase? = null,
    val isSubmitting: Boolean = false,
    val isSignedIn: Boolean = false,
) : UiState {
    // The default would print the password and the code.
    override fun toString(): String = "LoginState(step=$step, isSubmitting=$isSubmitting)"
}

sealed interface LoginIntent : UiIntent {
    data class EmailChanged(val value: String) : LoginIntent
    data class PasswordChanged(val value: String) : LoginIntent
    data class CodeChanged(val value: String) : LoginIntent

    /** Sends whatever the current step asks for. */
    data object Submit : LoginIntent

    /** Switches between an authenticator code and a backup code. */
    data object ToggleBackupCode : LoginIntent

    /** Leaves the code step for the password step. */
    data object BackToPassword : LoginIntent
}

sealed interface LoginEffect : UiEffect

private const val ENROLMENT_REQUIRED_CODE = "MFA_ENROLMENT_REQUIRED"

/** What the server answers to a wrong email or password. */
private const val SERVER_WRONG_CREDENTIALS = "Invalid email or password"

/**
 * @param initialMessage Why the sign-in screen is showing, as a key of the words table
 */
class LoginViewModel(
    private val login: LoginUseCase,
    private val completeMfaLogin: CompleteMfaLoginUseCase,
    initialMessage: String? = null,
    private val context: CoroutineContext = Dispatchers.Main.immediate,
) : BaseViewModel<LoginState, LoginIntent, LoginEffect>() {

    /** Names the sign-in waiting for its second factor. Kept in memory only. */
    private var mfaToken: String? = null

    // Not through initialState(): the base class asks for it before this class has its properties.
    init {
        setState { copy(message = initialMessage?.let { Phrase(it) }) }
    }

    override fun initialState() = LoginState()

    override fun handleIntent(intent: LoginIntent) {
        if (currentState.isSubmitting) return
        when (intent) {
            is LoginIntent.EmailChanged -> setState { copy(email = intent.value, emailError = null) }
            is LoginIntent.PasswordChanged ->
                setState { copy(password = intent.value, passwordError = null) }
            is LoginIntent.CodeChanged -> setState { copy(code = intent.value, codeError = null) }
            LoginIntent.ToggleBackupCode ->
                setState { copy(useBackupCode = !useBackupCode, code = "", codeError = null) }
            LoginIntent.BackToPassword -> backToPassword(message = null)
            LoginIntent.Submit -> submit()
        }
    }

    private fun submit() {
        val token = mfaToken
        setState {
            copy(isSubmitting = true, emailError = null, passwordError = null, codeError = null, message = null)
        }
        viewModelScope.launch(context) {
            if (token == null) submitPassword() else submitCode(token)
        }
    }

    private suspend fun submitPassword() {
        when (val result = login(currentState.email.trim(), currentState.password)) {
            is Result.Success -> when (val answer = result.data) {
                is LoginResult.SignedIn -> signedIn()
                is LoginResult.TwoFactorRequired -> {
                    mfaToken = answer.mfaToken
                    setState { copy(step = LoginStep.Code, password = "", isSubmitting = false) }
                }
            }
            is Result.Error -> showPasswordError(result.error)
        }
    }

    private suspend fun submitCode(token: String) {
        val code = currentState.code
        val factor = if (currentState.useBackupCode) {
            SecondFactor.BackupCode(code)
        } else {
            SecondFactor.AuthenticatorCode(code)
        }
        when (val result = completeMfaLogin(token, factor)) {
            is Result.Success -> signedIn()
            is Result.Error -> showCodeError(result.error)
        }
    }

    private fun signedIn() {
        mfaToken = null
        setState { copy(password = "", code = "", isSubmitting = false, isSignedIn = true) }
    }

    private fun backToPassword(message: Phrase?) {
        mfaToken = null
        setState {
            LoginState(email = email, message = message)
        }
    }

    private fun showPasswordError(error: NetworkError) {
        setState { copy(isSubmitting = false) }
        when (error) {
            is NetworkError.ValidationError -> setState {
                val onFields = error.errors.filterKeys { it == "email" || it == "password" }
                val rest = (error.errors - onFields.keys).values.joinToString("\n")
                copy(
                    emailError = onFields["email"],
                    passwordError = onFields["password"],
                    message = rest.ifEmpty { null }?.let { Phrase(it) },
                )
            }
            is NetworkError.Unauthorized ->
                setState {
                    val reason = parseApiErrorBody(error.errorBody)?.sentence
                    copy(message = Phrase(reason ?: "login.wrong_credentials"))
                }
            is NetworkError.Forbidden -> setState { copy(message = refusal(error)) }
            else -> setState { copy(message = general(error)) }
        }
    }

    private fun showCodeError(error: NetworkError) {
        setState { copy(isSubmitting = false) }
        when (error) {
            is NetworkError.ValidationError ->
                setState { copy(codeError = error.errors.values.joinToString("\n")) }
            // The challenge is used up or too old, or the account changed: start over.
            is NetworkError.Unauthorized -> {
                val reason = parseApiErrorBody(error.errorBody)?.sentence
                backToPassword(
                    message = Phrase(reason?.takeIf { it == SERVER_WRONG_CREDENTIALS } ?: "login.step_expired")
                )
            }
            else -> setState { copy(message = general(error)) }
        }
    }

    private fun refusal(error: NetworkError.Forbidden): Phrase {
        val body = parseApiErrorBody(error.errorBody)
        if (body?.code == ENROLMENT_REQUIRED_CODE) return Phrase("login.enrolment_required")
        return body?.sentence?.let { Phrase(it) } ?: general(error)
    }

    private fun general(error: NetworkError): Phrase = when {
        error !is NetworkError.TooManyRequests -> error.kindSentence()
        // One second is what the error reader fills in when the server names no wait.
        error.retryAfterSeconds <= 1 -> error.sentence()
        else -> Phrase("login.throttled", mapOf("duration" to durationPhrase(error.retryAfterSeconds.toLong())))
    }
}
