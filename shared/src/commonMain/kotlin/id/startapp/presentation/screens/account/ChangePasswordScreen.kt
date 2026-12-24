package id.startapp.presentation.screens.account

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.input.ImeAction
import id.startapp.presentation.ui.components.button.PrimaryButtonFullWidth
import id.startapp.presentation.ui.components.input.PasswordField
import id.startapp.presentation.ui.components.input.PasswordRequirements
import id.startapp.presentation.words.LocalWords

@Composable
fun ChangePasswordScreen(viewModel: ChangePasswordViewModel, back: () -> Unit) {
    val state by viewModel.state.collectAsState()
    val onIntent = viewModel::onIntent
    val words = LocalWords.current

    SecurityPage(title = words("security.password.title"), back = back, message = state.message) {
        if (state.isDone) {
            Text(text = words("security.password.done"), style = MaterialTheme.typography.bodyLarge)
            PrimaryButtonFullWidth(text = words("security.done"), onClick = back)
            return@SecurityPage
        }
        Passwords(state, onIntent)
        PrimaryButtonFullWidth(
            text = words(if (state.isSubmitting) "auth.sending" else "security.password.submit"),
            onClick = { onIntent(ChangePasswordIntent.Submit) },
            enabled = !state.isSubmitting,
        )
    }
}

@Composable
private fun Passwords(state: ChangePasswordState, onIntent: (ChangePasswordIntent) -> Unit) {
    val words = LocalWords.current
    PasswordField(
        value = state.current,
        onValueChange = { onIntent(ChangePasswordIntent.CurrentChanged(it)) },
        externalLabel = words("security.password.current"),
        error = state.currentError?.let { words(it) },
        enabled = !state.isSubmitting,
        imeAction = ImeAction.Next,
    )
    PasswordField(
        value = state.password,
        onValueChange = { onIntent(ChangePasswordIntent.PasswordChanged(it)) },
        externalLabel = words("auth.new_password"),
        error = state.passwordError?.let { words(it) },
        enabled = !state.isSubmitting,
        imeAction = ImeAction.Next,
    )
    PasswordRequirements(state.password)
    PasswordField(
        value = state.confirmation,
        onValueChange = { onIntent(ChangePasswordIntent.ConfirmationChanged(it)) },
        externalLabel = words("auth.confirm_password"),
        error = state.confirmationError?.let { words(it) },
        enabled = !state.isSubmitting,
        imeAction = ImeAction.Done,
        keyboardActions = KeyboardActions(onDone = { onIntent(ChangePasswordIntent.Submit) }),
    )
}
