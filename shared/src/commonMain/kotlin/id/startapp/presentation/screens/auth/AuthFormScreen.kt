package id.startapp.presentation.screens.auth

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import id.startapp.presentation.ui.components.button.LinkButton
import id.startapp.presentation.ui.components.button.PrimaryButtonFullWidth
import id.startapp.presentation.ui.components.input.AppTextField
import id.startapp.presentation.ui.components.input.PasswordField
import id.startapp.presentation.ui.components.input.PasswordRequirements
import id.startapp.presentation.words.LocalWords

@Composable
fun AuthFormScreen(viewModel: AuthFormViewModel, back: () -> Unit, termsUrl: String?) {
    val state by viewModel.state.collectAsState()
    val onIntent = viewModel::onIntent
    val words = LocalWords.current
    val form = viewModel.form
    val prefix = when (form) {
        AuthForm.Register -> "auth.register"
        AuthForm.VerifyEmail -> "auth.verify"
        AuthForm.ForgotPassword -> "auth.forgot"
        AuthForm.ResetPassword -> "auth.reset"
    }

    AuthPage(title = words("$prefix.title"), message = state.message) {
        if (form != AuthForm.Register) {
            Text(text = words("$prefix.intro"), style = MaterialTheme.typography.bodyMedium)
        }
        EmailInput(form, state, onIntent)
        if (form == AuthForm.VerifyEmail || form == AuthForm.ResetPassword) CodeInput(form, state, onIntent)
        if (form == AuthForm.Register || form == AuthForm.ResetPassword) PasswordInputs(form, state, onIntent)
        if (form == AuthForm.Register && termsUrl != null) Terms(termsUrl)
        PrimaryButtonFullWidth(
            text = words(if (state.isSubmitting) "auth.sending" else "$prefix.submit"),
            onClick = { onIntent(AuthFormIntent.Submit) },
            enabled = !state.isSubmitting,
        )
        LinkButton(text = words("login.back"), onClick = back, enabled = !state.isSubmitting)
    }
}

/** The keyboard's Done sends the form. */
private fun submitOnDone(onIntent: (AuthFormIntent) -> Unit) =
    KeyboardActions(onDone = { onIntent(AuthFormIntent.Submit) })

@Composable
private fun EmailInput(form: AuthForm, state: AuthFormState, onIntent: (AuthFormIntent) -> Unit) {
    val words = LocalWords.current
    AppTextField(
        value = state.email,
        onValueChange = { onIntent(AuthFormIntent.EmailChanged(it)) },
        externalLabel = words("login.email"),
        error = state.emailError?.let { words(it) },
        enabled = !state.isSubmitting,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            imeAction = if (form == AuthForm.ForgotPassword) ImeAction.Done else ImeAction.Next,
        ),
        keyboardActions = submitOnDone(onIntent),
    )
}

/** One field rather than a box per digit, so that the code can be pasted from the email. */
@Composable
private fun CodeInput(form: AuthForm, state: AuthFormState, onIntent: (AuthFormIntent) -> Unit) {
    val words = LocalWords.current
    AppTextField(
        value = state.code,
        onValueChange = { onIntent(AuthFormIntent.CodeChanged(it)) },
        externalLabel = words("auth.code"),
        error = state.codeError?.let { words(it) },
        enabled = !state.isSubmitting,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            imeAction = if (form == AuthForm.ResetPassword) ImeAction.Next else ImeAction.Done,
        ),
        keyboardActions = submitOnDone(onIntent),
    )
}

@Composable
private fun PasswordInputs(form: AuthForm, state: AuthFormState, onIntent: (AuthFormIntent) -> Unit) {
    val words = LocalWords.current
    PasswordField(
        value = state.password,
        onValueChange = { onIntent(AuthFormIntent.PasswordChanged(it)) },
        externalLabel = words(if (form == AuthForm.Register) "login.password" else "auth.new_password"),
        error = state.passwordError?.let { words(it) },
        enabled = !state.isSubmitting,
        imeAction = ImeAction.Next,
    )
    PasswordRequirements(state.password)
    PasswordField(
        value = state.confirmation,
        onValueChange = { onIntent(AuthFormIntent.ConfirmationChanged(it)) },
        externalLabel = words("auth.confirm_password"),
        error = state.confirmationError?.let { words(it) },
        enabled = !state.isSubmitting,
        imeAction = ImeAction.Done,
        keyboardActions = submitOnDone(onIntent),
    )
}

@Composable
private fun Terms(url: String) {
    val words = LocalWords.current
    val uriHandler = LocalUriHandler.current
    Text(text = words("auth.register.terms"), style = MaterialTheme.typography.bodySmall)
    LinkButton(text = words("auth.register.read_terms"), onClick = { uriHandler.openUri(url) })
}
