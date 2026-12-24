package id.startapp.presentation.screens.login

import id.startapp.application.usecases.auth.CompleteMfaLoginUseCase
import id.startapp.application.usecases.auth.EnrolAtSignInUseCase
import id.startapp.application.usecases.auth.LoginUseCase
import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.parseApiErrorBody
import id.startapp.presentation.screens.auth.codeProblem
import id.startapp.presentation.screens.auth.formMessage
import id.startapp.presentation.screens.auth.typedCode
import id.startapp.presentation.util.sentence
import id.startapp.presentation.viewmodel.BaseViewModel
import id.startapp.presentation.viewmodel.UiEffect
import id.startapp.presentation.viewmodel.UiIntent
import id.startapp.presentation.viewmodel.UiState
import id.startapp.presentation.words.Phrase
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

enum class LoginStep { Password, Code, SetUpTwoFactor, BackupCodes }

data class LoginState(
    val step: LoginStep = LoginStep.Password,
    val email: String = "",
    val password: String = "",
    val code: String = "",
    val useBackupCode: Boolean = false,
    /** What to add to an authenticator app; null while it is being asked for. */
    val setup: TwoFactorSetup? = null,
    /** Shown once, after the setup and before signing in. */
    val backupCodes: List<String> = emptyList(),
    /** Field errors are keys of the words table or the server's own message. */
    val emailError: String? = null,
    val passwordError: String? = null,
    val codeError: String? = null,
    /** A message that belongs to no field. */
    val message: Phrase? = null,
    /** What was just done elsewhere, such as a password reset. */
    val notice: Phrase? = null,
    val isSubmitting: Boolean = false,
    val isSignedIn: Boolean = false,
    /** The password was right, but the email has to be verified first. */
    val needsVerification: Boolean = false,
) : UiState {
    // The default would print the password, the codes and the setup secret.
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

    /** Leaves a later step for the password step. */
    data object BackToPassword : LoginIntent

    /** The backup codes were saved. */
    data object FinishSetup : LoginIntent

    /** The verification screen was opened, so coming back does not open it again. */
    data object VerificationOpened : LoginIntent
}

sealed interface LoginEffect : UiEffect

/** What the server answers to a wrong email or password. */
private const val SERVER_WRONG_CREDENTIALS = "Invalid email or password"

/**
 * @param initialMessage Why the sign-in screen is showing, as a key of the words table
 */
class LoginViewModel(
    private val login: LoginUseCase,
    private val completeMfaLogin: CompleteMfaLoginUseCase,
    private val enrol: EnrolAtSignInUseCase,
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

    /** Fills in the email and says what was just done, for someone coming from another screen. */
    fun welcome(email: String, notice: String?) {
        if (notice == null) return
        setState {
            copy(email = email, password = "", message = null, passwordError = null, notice = Phrase(notice))
        }
    }

    override fun handleIntent(intent: LoginIntent) {
        if (currentState.isSubmitting) return
        when (intent) {
            is LoginIntent.EmailChanged -> setState { copy(email = intent.value, emailError = null) }
            is LoginIntent.PasswordChanged ->
                setState { copy(password = intent.value, passwordError = null) }
            is LoginIntent.CodeChanged -> setState {
                val typed = intent.value
                val code = if (step == LoginStep.SetUpTwoFactor) typedCode(typed, isBackupCode = false) else typed
                copy(code = code, codeError = null)
            }
            LoginIntent.ToggleBackupCode ->
                setState { copy(useBackupCode = !useBackupCode, code = "", codeError = null) }
            LoginIntent.BackToPassword -> backToPassword(message = null)
            LoginIntent.Submit -> submit()
            LoginIntent.FinishSetup -> signedIn()
            LoginIntent.VerificationOpened -> setState { copy(needsVerification = false) }
        }
    }

    private fun submit() {
        val token = mfaToken
        setState {
            copy(isSubmitting = true, emailError = null, passwordError = null, codeError = null, message = null, notice = null)
        }
        viewModelScope.launch(context) {
            when {
                token == null -> submitPassword()
                currentState.step == LoginStep.Code -> submitCode(token)
                else -> submitSetup(token)
            }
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
                is LoginResult.TwoFactorSetupRequired -> {
                    mfaToken = answer.mfaToken
                    setState { copy(step = LoginStep.SetUpTwoFactor, password = "") }
                    submitSetup(answer.mfaToken)
                }
                LoginResult.EmailNotVerified ->
                    setState { copy(email = email.trim(), password = "", isSubmitting = false, needsVerification = true) }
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

    /** Asks for the secret while there is none, then sends the code that confirms it. */
    private suspend fun submitSetup(token: String) {
        if (currentState.setup == null) {
            when (val result = enrol.start(token)) {
                is Result.Success -> setState { copy(setup = result.data, isSubmitting = false) }
                is Result.Error -> showCodeError(result.error)
            }
            return
        }
        val code = currentState.code
        val problem = codeProblem(code, isBackupCode = false)
        if (problem != null) {
            setState { copy(codeError = problem, isSubmitting = false) }
            return
        }
        when (val result = enrol.confirm(token, code)) {
            is Result.Success -> {
                mfaToken = null
                val codes = result.data
                setState { LoginState(step = LoginStep.BackupCodes, email = email, backupCodes = codes) }
            }
            is Result.Error -> showCodeError(result.error)
        }
    }

    private fun signedIn() {
        mfaToken = null
        setState {
            copy(password = "", code = "", backupCodes = emptyList(), isSubmitting = false, isSignedIn = true)
        }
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
            else -> setState { copy(message = error.formMessage()) }
        }
    }

    private fun showCodeError(error: NetworkError) {
        setState { copy(isSubmitting = false) }
        when (error) {
            is NetworkError.ValidationError -> setState {
                // The setup checks its code here first, so a refusal is the server's, in English only.
                val reason = if (step == LoginStep.SetUpTwoFactor) {
                    "two_factor.code_refused"
                } else {
                    error.errors.values.joinToString("\n")
                }
                copy(codeError = reason)
            }
            // The challenge is used up or too old, or the account changed: start over.
            is NetworkError.Unauthorized -> {
                val reason = parseApiErrorBody(error.errorBody)?.sentence
                backToPassword(
                    message = Phrase(reason?.takeIf { it == SERVER_WRONG_CREDENTIALS } ?: "login.step_expired")
                )
            }
            else -> setState { copy(message = error.formMessage()) }
        }
    }
}
