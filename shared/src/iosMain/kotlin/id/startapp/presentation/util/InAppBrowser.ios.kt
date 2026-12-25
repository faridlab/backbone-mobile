package id.startapp.presentation.util

import androidx.compose.runtime.Composable
import platform.Foundation.NSURL
import platform.SafariServices.SFSafariViewController

@Composable
actual fun rememberInAppBrowser(): InAppBrowser = SafariBrowser

internal object SafariBrowser : InAppBrowser {

    override fun open(url: String): Boolean {
        val address = url.takeIf(::isWebAddress)?.let { NSURL.URLWithString(it) } ?: return false
        val presenter = topViewController() ?: return false
        presenter.presentViewController(SFSafariViewController(uRL = address), animated = true, completion = null)
        return true
    }

    override fun close() {
        (topViewController() as? SFSafariViewController)?.dismissViewControllerAnimated(true, completion = null)
    }
}
