package id.startapp.presentation.screens.account

import id.startapp.domain.auth.TwoFactorSettings
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.screens.auth.formMessage
import id.startapp.presentation.screens.auth.typedCode
import id.startapp.presentation.screens.auth.codeProblem
import id.startapp.presentation.viewmodel.BaseViewModel
import id.startapp.presentation.viewmodel.UiEffect
import id.startapp.presentation.viewmodel.UiIntent
import id.startapp.presentation.viewmodel.UiState
import id.startapp.presentation.words.Phrase
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

sealed interface TwoFactorStep {
    /** Being read, or could not be read. */
    data object Unknown : TwoFactorStep
    data object Off : TwoFactorStep
    data class On(val backupCodesRemaining: Int) : TwoFactorStep
    data class Setup(val setup: TwoFactorSetup) : TwoFactorStep

    /** Shown once; leaving the step drops them. */
    data class BackupCodes(val codes: List<String>) : TwoFactorStep {
        // The default would print the codes.
        override fun toString(): String = "BackupCodes"
    }

    data object TurnOff : TwoFactorStep
    data object NewCodes : TwoFactorStep
}

data class TwoFactorState(
    val step: TwoFactorStep = TwoFactorStep.Unknown,
    val code: String = "",
    /** Turning off can be proven with a backup code instead. */
    val useBackupCode: Boolean = false,
    /** A key of the words table. */
    val codeError: String? = null,
    /** A message that belongs to no field. */
    val message: Phrase? = null,
    val isSubmitting: Boolean = false,
) : UiState {
    // The default would print the typed code.
    override fun toString(): String = "TwoFactorState(step=$step, isSubmitting=$isSubmitting)"
}

sealed interface TwoFactorIntent : UiIntent {
    data object Reload : TwoFactorIntent
    data object TurnOn : TwoFactorIntent
    data object AskTurnOff : TwoFactorIntent
    data object AskNewCodes : TwoFactorIntent
    data class CodeChanged(val value: String) : TwoFactorIntent
    data object ToggleBackupCode : TwoFactorIntent

    /** Sends the code for whatever the current step asks it for. */
    data object Submit : TwoFactorIntent
    data object Cancel : TwoFactorIntent

    /** The backup codes were saved. */
    data object Done : TwoFactorIntent
}

sealed interface TwoFactorEffect : UiEffect

/** Two-factor sign-in of the signed-in person. The secret and codes live only in [state]. */
class TwoFactorViewModel(
    private val settings: TwoFactorSettings,
    private val context: CoroutineContext = Dispatchers.Main.immediate,
) : BaseViewModel<TwoFactorState, TwoFactorIntent, TwoFactorEffect>() {

    // Not through initialState(): the base class asks for it before this class has its properties.
    init {
        load()
    }

    override fun initialState() = TwoFactorState()

    override fun handleIntent(intent: TwoFactorIntent) {
        if (currentState.isSubmitting) return
        when (intent) {
            TwoFactorIntent.Reload, TwoFactorIntent.Cancel, TwoFactorIntent.Done -> load()
            TwoFactorIntent.TurnOn -> turnOn()
            TwoFactorIntent.AskTurnOff -> setState { TwoFactorState(TwoFactorStep.TurnOff) }
            TwoFactorIntent.AskNewCodes -> setState { TwoFactorState(TwoFactorStep.NewCodes) }
            is TwoFactorIntent.CodeChanged ->
                setState { copy(code = typedCode(intent.value, useBackupCode), codeError = null) }
            TwoFactorIntent.ToggleBackupCode ->
                setState { copy(useBackupCode = !useBackupCode, code = "", codeError = null) }
            TwoFactorIntent.Submit -> submit()
        }
    }

    private fun load(message: Phrase? = null) {
        setState { TwoFactorState(isSubmitting = true, message = message) }
        viewModelScope.launch(context) {
            when (val result = settings.status()) {
                is Result.Success -> setState {
                    val status = result.data
                    val step = if (status.enrolled) {
                        TwoFactorStep.On(status.backupCodesRemaining)
                    } else {
                        TwoFactorStep.Off
                    }
                    copy(step = step, isSubmitting = false)
                }
                is Result.Error -> setState { copy(message = result.error.formMessage(), isSubmitting = false) }
            }
        }
    }

    private fun turnOn() = send({ settings.startEnrolment() }) { TwoFactorState(TwoFactorStep.Setup(it)) }

    private fun submit() {
        val state = currentState
        val problem = codeProblem(state.code, state.useBackupCode)
        if (problem != null) {
            setState { copy(codeError = problem) }
            return
        }
        when (state.step) {
            is TwoFactorStep.Setup -> send({ settings.confirmEnrolment(state.code) }) {
                TwoFactorState(TwoFactorStep.BackupCodes(it))
            }
            TwoFactorStep.NewCodes -> send({ settings.newBackupCodes(state.code) }) {
                TwoFactorState(TwoFactorStep.BackupCodes(it))
            }
            TwoFactorStep.TurnOff -> send({ settings.turnOff(state.factor()) }) {
                TwoFactorState(TwoFactorStep.Off)
            }
            else -> Unit
        }
    }

    private fun TwoFactorState.factor(): SecondFactor =
        if (useBackupCode) SecondFactor.BackupCode(code.trim()) else SecondFactor.AuthenticatorCode(code)

    private fun <T> send(request: suspend () -> Result<T>, then: (T) -> TwoFactorState) {
        setState { copy(codeError = null, message = null, isSubmitting = true) }
        viewModelScope.launch(context) {
            when (val result = request()) {
                is Result.Success -> setState { then(result.data) }
                is Result.Error -> showError(result.error)
            }
        }
    }

    private fun showError(error: NetworkError) {
        when {
            // Turned on or off elsewhere, or the enrolment is gone: show how it stands now.
            error is NetworkError.ConflictError -> load(Phrase("two_factor.changed"))
            error is NetworkError.ValidationError && currentState.step != TwoFactorStep.Off ->
                setState { copy(codeError = "two_factor.code_refused", isSubmitting = false) }
            else -> setState { copy(message = error.formMessage(), isSubmitting = false) }
        }
    }
}
