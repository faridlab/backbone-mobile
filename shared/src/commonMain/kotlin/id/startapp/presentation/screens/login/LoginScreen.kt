package id.startapp.presentation.screens.login

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.input.KeyboardType
import id.startapp.presentation.screens.auth.AuthPage
import id.startapp.presentation.screens.auth.BackupCodesStep
import id.startapp.presentation.screens.auth.LoginLinks
import id.startapp.presentation.screens.auth.TwoFactorSetupStep
import id.startapp.presentation.ui.components.button.LinkButton
import id.startapp.presentation.ui.components.button.PrimaryButtonFullWidth
import id.startapp.presentation.ui.components.input.AppTextField
import id.startapp.presentation.ui.components.input.PasswordField
import id.startapp.presentation.words.LocalWords

@Composable
fun LoginScreen(viewModel: LoginViewModel, links: LoginLinks, onClose: (() -> Unit)? = null) {
    val state by viewModel.state.collectAsState()
    val onIntent = viewModel::onIntent

    val words = LocalWords.current
    val title = when (state.step) {
        LoginStep.Password -> "login.title"
        LoginStep.Code -> "login.two_factor_title"
        LoginStep.SetUpTwoFactor -> "two_factor.title"
        LoginStep.BackupCodes -> "two_factor.codes_title"
    }
    AuthPage(title = words(title), message = state.message, onClose = onClose) {
        state.notice?.let {
            Text(
                text = words(it),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        when (state.step) {
            LoginStep.Password -> {
                PasswordStep(state, onIntent)
                Links(state, links)
            }
            LoginStep.Code -> CodeStep(state, onIntent)
            LoginStep.SetUpTwoFactor -> SetupStep(state, onIntent)
            LoginStep.BackupCodes -> BackupCodesStep(state.backupCodes) { onIntent(LoginIntent.FinishSetup) }
        }
    }
}

@Composable
private fun Links(state: LoginState, links: LoginLinks) {
    val words = LocalWords.current
    listOf(
        "auth.link.forgot" to links.forgotPassword,
        "auth.link.register" to links.register,
        "auth.link.verify" to links.verifyEmail,
    ).forEach { (key, open) ->
        if (open != null) {
            LinkButton(text = words(key), onClick = { open(state.email) }, enabled = !state.isSubmitting)
        }
    }
}

@Composable
private fun PasswordStep(state: LoginState, onIntent: (LoginIntent) -> Unit) {
    val words = LocalWords.current
    AppTextField(
        value = state.email,
        onValueChange = { onIntent(LoginIntent.EmailChanged(it)) },
        externalLabel = words("login.email"),
        error = state.emailError?.let { words(it) },
        enabled = !state.isSubmitting,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
    )
    PasswordField(
        value = state.password,
        onValueChange = { onIntent(LoginIntent.PasswordChanged(it)) },
        externalLabel = words("login.password"),
        error = state.passwordError?.let { words(it) },
        enabled = !state.isSubmitting,
    )
    SubmitButton(state, onIntent)
}

@Composable
private fun CodeStep(state: LoginState, onIntent: (LoginIntent) -> Unit) {
    val words = LocalWords.current
    val backup = state.useBackupCode
    AppTextField(
        value = state.code,
        onValueChange = { onIntent(LoginIntent.CodeChanged(it)) },
        externalLabel = words(if (backup) "login.backup_code" else "login.authenticator_code"),
        error = state.codeError?.let { words(it) },
        enabled = !state.isSubmitting,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (backup) KeyboardType.Ascii else KeyboardType.Number,
        ),
    )
    SubmitButton(state, onIntent)
    LinkButton(
        text = words(if (backup) "login.use_authenticator" else "login.use_backup"),
        onClick = { onIntent(LoginIntent.ToggleBackupCode) },
        enabled = !state.isSubmitting,
    )
    LinkButton(
        text = words("login.back"),
        onClick = { onIntent(LoginIntent.BackToPassword) },
        enabled = !state.isSubmitting,
    )
}

@Composable
private fun SetupStep(state: LoginState, onIntent: (LoginIntent) -> Unit) {
    val words = LocalWords.current
    val setup = state.setup
    if (setup != null) {
        TwoFactorSetupStep(
            setup = setup,
            code = state.code,
            codeError = state.codeError,
            isSubmitting = state.isSubmitting,
            onCodeChange = { onIntent(LoginIntent.CodeChanged(it)) },
            onConfirm = { onIntent(LoginIntent.Submit) },
        )
    } else if (state.isSubmitting) {
        Text(words("two_factor.loading"))
    } else {
        PrimaryButtonFullWidth(text = words("common.try_again"), onClick = { onIntent(LoginIntent.Submit) })
    }
    LinkButton(
        text = words("login.back"),
        onClick = { onIntent(LoginIntent.BackToPassword) },
        enabled = !state.isSubmitting,
    )
}

@Composable
private fun SubmitButton(state: LoginState, onIntent: (LoginIntent) -> Unit) {
    PrimaryButtonFullWidth(
        text = LocalWords.current(if (state.isSubmitting) "login.submitting" else "login.submit"),
        onClick = { onIntent(LoginIntent.Submit) },
        enabled = !state.isSubmitting,
    )
}
