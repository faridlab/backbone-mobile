package id.startapp.presentation.util

import androidx.compose.runtime.Composable

/**
 * Opens a web page over the app in the system's own browser tab: Chrome Custom Tabs on Android,
 * SFSafariViewController on iOS. The app cannot read the page, so it suits a payment or sign-in page.
 *
 * The page ends the visit by opening `<the app's URL scheme>://return`, which brings the app back without the tab.
 * Any page or app can open that address, so it carries nothing: ask the server what happened.
 */
interface InAppBrowser {
    /** False when [url] is not a web address or nothing on the device can show it. */
    fun open(url: String): Boolean

    /** Takes the tab away if it is still open. */
    fun close()
}

@Composable
expect fun rememberInAppBrowser(): InAppBrowser

/** Neither platform's browser tab takes anything else, and iOS stops the app when given it. */
internal fun isWebAddress(url: String): Boolean =
    url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)
