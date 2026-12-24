package id.startapp.presentation.util

import androidx.compose.runtime.Composable

/**
 * Puts a secret on the clipboard. Call it only for a deliberate tap. Android is told that the text
 * is sensitive, so that it is not shown in the clipboard's preview.
 */
@Composable
expect fun rememberSecretCopier(): (String) -> Unit
