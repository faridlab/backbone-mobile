package id.startapp.presentation.screens.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import id.startapp.presentation.ui.components.button.LinkButton
import id.startapp.presentation.ui.components.button.PrimaryButtonFullWidth
import id.startapp.presentation.ui.components.input.AppTextField
import id.startapp.presentation.ui.components.input.PasswordField

@Composable
fun LoginScreen(viewModel: LoginViewModel) {
    val state by viewModel.state.collectAsState()
    val onIntent = viewModel::onIntent

    Box(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val title = if (state.step == LoginStep.Password) "Sign in" else "Two-factor sign-in"
            Text(text = title, style = MaterialTheme.typography.headlineMedium)
            state.message?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            when (state.step) {
                LoginStep.Password -> PasswordStep(state, onIntent)
                LoginStep.Code -> CodeStep(state, onIntent)
            }
        }
    }
}

@Composable
private fun PasswordStep(state: LoginState, onIntent: (LoginIntent) -> Unit) {
    AppTextField(
        value = state.email,
        onValueChange = { onIntent(LoginIntent.EmailChanged(it)) },
        externalLabel = "Email",
        error = state.emailError,
        enabled = !state.isSubmitting,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
    )
    PasswordField(
        value = state.password,
        onValueChange = { onIntent(LoginIntent.PasswordChanged(it)) },
        externalLabel = "Password",
        error = state.passwordError,
        enabled = !state.isSubmitting,
    )
    SubmitButton(state, onIntent)
}

@Composable
private fun CodeStep(state: LoginState, onIntent: (LoginIntent) -> Unit) {
    val backup = state.useBackupCode
    AppTextField(
        value = state.code,
        onValueChange = { onIntent(LoginIntent.CodeChanged(it)) },
        externalLabel = if (backup) "Backup code" else "Code from your authenticator app",
        error = state.codeError,
        enabled = !state.isSubmitting,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (backup) KeyboardType.Ascii else KeyboardType.Number,
        ),
    )
    SubmitButton(state, onIntent)
    LinkButton(
        text = if (backup) "Use an authenticator code" else "Use a backup code",
        onClick = { onIntent(LoginIntent.ToggleBackupCode) },
        enabled = !state.isSubmitting,
    )
    LinkButton(
        text = "Back to sign in",
        onClick = { onIntent(LoginIntent.BackToPassword) },
        enabled = !state.isSubmitting,
    )
}

@Composable
private fun SubmitButton(state: LoginState, onIntent: (LoginIntent) -> Unit) {
    PrimaryButtonFullWidth(
        text = if (state.isSubmitting) "Signing in..." else "Sign in",
        onClick = { onIntent(LoginIntent.Submit) },
        enabled = !state.isSubmitting,
    )
}
