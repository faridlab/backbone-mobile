package id.startapp.presentation.appearance

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import platform.UIKit.UIApplication
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIWindow

@Composable
internal actual fun SystemBarsAppearance(mode: ThemeMode, dark: Boolean) {
    // Following the device has to be left unspecified: an override would also change what the
    // app reads as the device's setting.
    val style = when (mode) {
        ThemeMode.System -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
        ThemeMode.Light -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
        ThemeMode.Dark -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
    }
    SideEffect {
        UIApplication.sharedApplication.windows.forEach { (it as UIWindow).overrideUserInterfaceStyle = style }
    }
}
