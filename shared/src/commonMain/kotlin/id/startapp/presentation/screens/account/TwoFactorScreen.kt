package id.startapp.presentation.screens.account

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import id.startapp.presentation.screens.auth.BackupCodesStep
import id.startapp.presentation.screens.auth.CodeField
import id.startapp.presentation.screens.auth.TwoFactorSetupStep
import id.startapp.presentation.ui.components.button.LinkButton
import id.startapp.presentation.ui.components.button.PrimaryButtonFullWidth
import id.startapp.presentation.ui.components.button.SecondaryButton
import id.startapp.presentation.words.LocalWords

@Composable
fun TwoFactorScreen(viewModel: TwoFactorViewModel, back: () -> Unit) {
    val state by viewModel.state.collectAsState()
    val onIntent = viewModel::onIntent
    val words = LocalWords.current

    SecurityPage(title = words("two_factor.title"), back = back, message = state.message) {
        when (val step = state.step) {
            TwoFactorStep.Unknown -> if (state.isSubmitting) {
                Text(words("two_factor.loading"))
            } else {
                PrimaryButtonFullWidth(text = words("common.try_again"), onClick = { onIntent(TwoFactorIntent.Reload) })
            }
            TwoFactorStep.Off -> Off(state, onIntent)
            is TwoFactorStep.On -> On(step, onIntent)
            is TwoFactorStep.Setup -> {
                TwoFactorSetupStep(
                    setup = step.setup,
                    code = state.code,
                    codeError = state.codeError,
                    isSubmitting = state.isSubmitting,
                    onCodeChange = { onIntent(TwoFactorIntent.CodeChanged(it)) },
                    onConfirm = { onIntent(TwoFactorIntent.Submit) },
                )
                Cancel(state, onIntent)
            }
            is TwoFactorStep.BackupCodes -> BackupCodesStep(step.codes) { onIntent(TwoFactorIntent.Done) }
            TwoFactorStep.NewCodes -> {
                Text(words("two_factor.new_codes_intro"))
                Proof(state, onIntent, submit = "two_factor.new_codes")
                Cancel(state, onIntent)
            }
            TwoFactorStep.TurnOff -> TurnOff(state, onIntent)
        }
    }
}

@Composable
private fun Off(state: TwoFactorState, onIntent: (TwoFactorIntent) -> Unit) {
    val words = LocalWords.current
    Text(words("two_factor.off"), style = MaterialTheme.typography.bodyLarge)
    PrimaryButtonFullWidth(
        text = words("two_factor.turn_on"),
        onClick = { onIntent(TwoFactorIntent.TurnOn) },
        enabled = !state.isSubmitting,
    )
}

@Composable
private fun On(step: TwoFactorStep.On, onIntent: (TwoFactorIntent) -> Unit) {
    val words = LocalWords.current
    Text(words("two_factor.on"), style = MaterialTheme.typography.bodyLarge)
    Text(words("two_factor.codes_left", mapOf("number" to step.backupCodesRemaining)))
    SecondaryButton(text = words("two_factor.new_codes"), onClick = { onIntent(TwoFactorIntent.AskNewCodes) })
    SecondaryButton(text = words("two_factor.turn_off"), onClick = { onIntent(TwoFactorIntent.AskTurnOff) })
}

@Composable
private fun TurnOff(state: TwoFactorState, onIntent: (TwoFactorIntent) -> Unit) {
    val words = LocalWords.current
    Text(words("two_factor.turn_off_intro"))
    Proof(state, onIntent, submit = "two_factor.turn_off")
    LinkButton(
        text = words(if (state.useBackupCode) "login.use_authenticator" else "login.use_backup"),
        onClick = { onIntent(TwoFactorIntent.ToggleBackupCode) },
        enabled = !state.isSubmitting,
    )
    Cancel(state, onIntent)
}

@Composable
private fun Proof(state: TwoFactorState, onIntent: (TwoFactorIntent) -> Unit, submit: String) {
    CodeField(
        value = state.code,
        onValueChange = { onIntent(TwoFactorIntent.CodeChanged(it)) },
        onSubmit = { onIntent(TwoFactorIntent.Submit) },
        error = state.codeError,
        enabled = !state.isSubmitting,
        isBackupCode = state.useBackupCode,
    )
    PrimaryButtonFullWidth(
        text = LocalWords.current(if (state.isSubmitting) "auth.sending" else submit),
        onClick = { onIntent(TwoFactorIntent.Submit) },
        enabled = !state.isSubmitting,
    )
}

@Composable
private fun Cancel(state: TwoFactorState, onIntent: (TwoFactorIntent) -> Unit) {
    LinkButton(
        text = LocalWords.current("common.cancel"),
        onClick = { onIntent(TwoFactorIntent.Cancel) },
        enabled = !state.isSubmitting,
    )
}
