package id.startapp.presentation.util

import androidx.compose.runtime.Composable
import platform.UIKit.UIPasteboard

@Composable
actual fun rememberSecretCopier(): (String) -> Unit = { secret -> UIPasteboard.generalPasteboard.string = secret }
