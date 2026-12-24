package id.startapp.presentation.screens.auth

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.presentation.ui.components.button.PrimaryButtonFullWidth
import id.startapp.presentation.ui.components.button.TertiaryButton
import id.startapp.presentation.ui.components.input.AppTextField
import id.startapp.presentation.util.rememberSecretCopier
import id.startapp.presentation.words.LocalWords

/** Digits an authenticator app shows. */
private const val CODE_LENGTH = 6

/** What a code field holds after [typed]: digits only, unless it takes a backup code. */
internal fun typedCode(typed: String, isBackupCode: Boolean): String =
    if (isBackupCode) typed else typed.filter { it in '0'..'9' }.take(CODE_LENGTH)

/** Why [code] cannot be sent, as a key of the words table. */
internal fun codeProblem(code: String, isBackupCode: Boolean): String? = when {
    isBackupCode -> "error.backup_code_required".takeIf { code.isBlank() }
    else -> "error.code_six_digits".takeUnless { code.length == CODE_LENGTH }
}

/** One field for a code, whose keyboard's Done sends it. */
@Composable
internal fun CodeField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    error: String?,
    enabled: Boolean,
    isBackupCode: Boolean = false,
) {
    val words = LocalWords.current
    AppTextField(
        value = value,
        onValueChange = onValueChange,
        externalLabel = words(if (isBackupCode) "login.backup_code" else "login.authenticator_code"),
        error = error?.let { words(it) },
        enabled = enabled,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isBackupCode) KeyboardType.Ascii else KeyboardType.Number,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
    )
}

/** The secret, two ways to get it into an authenticator app, and the field that confirms it. */
@Composable
internal fun TwoFactorSetupStep(
    setup: TwoFactorSetup,
    code: String,
    codeError: String?,
    isSubmitting: Boolean,
    onCodeChange: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    val words = LocalWords.current
    val uriHandler = LocalUriHandler.current
    val copy = rememberSecretCopier()
    var noApp by remember { mutableStateOf(false) }

    Text(text = words("two_factor.setup_intro"), style = MaterialTheme.typography.bodyMedium)
    SelectionContainer {
        Text(text = setup.secret, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
    }
    TertiaryButton(text = words("two_factor.copy_key"), onClick = { copy(setup.secret) })
    TertiaryButton(
        text = words("two_factor.open_app"),
        // Android refuses an address that no installed app can open.
        onClick = { noApp = runCatching { uriHandler.openUri(setup.otpauthUrl) }.isFailure },
    )
    if (noApp) {
        Text(
            text = words("two_factor.no_app"),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    CodeField(code, onCodeChange, onConfirm, codeError, enabled = !isSubmitting)
    PrimaryButtonFullWidth(
        text = words(if (isSubmitting) "auth.sending" else "two_factor.confirm"),
        onClick = onConfirm,
        enabled = !isSubmitting,
    )
}

/** The backup codes, the one time they are shown. */
@Composable
internal fun BackupCodesStep(codes: List<String>, onDone: () -> Unit) {
    val words = LocalWords.current
    val copy = rememberSecretCopier()
    var copied by remember { mutableStateOf(false) }

    Text(
        text = words("two_factor.codes_warning"),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
    )
    SelectionContainer {
        Text(
            text = codes.joinToString("\n"),
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
        )
    }
    TertiaryButton(
        text = words(if (copied) "two_factor.copied" else "two_factor.copy_codes"),
        onClick = {
            copy(codes.joinToString("\n"))
            copied = true
        },
    )
    PrimaryButtonFullWidth(text = words("two_factor.codes_saved"), onClick = onDone)
}
