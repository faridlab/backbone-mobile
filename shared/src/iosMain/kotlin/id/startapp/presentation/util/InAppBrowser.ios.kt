package id.startapp.presentation.util

import androidx.compose.runtime.Composable
import platform.Foundation.NSURL
import platform.SafariServices.SFSafariViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController

@Composable
actual fun rememberInAppBrowser(): InAppBrowser = SafariBrowser

internal object SafariBrowser : InAppBrowser {

    override fun open(url: String): Boolean {
        val address = url.takeIf(::isWebAddress)?.let { NSURL.URLWithString(it) } ?: return false
        val presenter = topController() ?: return false
        presenter.presentViewController(SFSafariViewController(uRL = address), animated = true, completion = null)
        return true
    }

    override fun close() {
        (topController() as? SFSafariViewController)?.dismissViewControllerAnimated(true, completion = null)
    }

    private fun topController(): UIViewController? {
        var top = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
        while (true) top = top.presentedViewController ?: return top
    }
}
