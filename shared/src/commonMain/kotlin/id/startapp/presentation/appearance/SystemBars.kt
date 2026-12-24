package id.startapp.presentation.appearance

import androidx.compose.runtime.Composable

/**
 * Makes what the platform draws itself, such as the status bar's icons, fit the app's colours,
 * which can differ from the device's.
 *
 * @param mode the person's choice
 * @param dark whether the app is dark now
 */
@Composable
internal expect fun SystemBarsAppearance(mode: ThemeMode, dark: Boolean)
