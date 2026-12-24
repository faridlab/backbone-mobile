package id.startapp.presentation.util

import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSURL
import platform.Foundation.NSURLComponents
import platform.Foundation.NSURLQueryItem
import platform.Foundation.setValue
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.popoverPresentationController

/**
 * iOS sharing via the system share sheet (UIActivityViewController) and the
 * WhatsApp universal link.
 */
actual object ShareHelper {

    actual fun shareViaWhatsApp(phone: String, message: String) {
        val digits = phone.filter { it.isDigit() }
        if (digits.isEmpty()) return
        val url = whatsAppUrl(digits, message) ?: return
        UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>()) { opened ->
            if (!opened) shareText(message)
        }
    }

    internal fun whatsAppUrl(digits: String, message: String): NSURL? =
        NSURLComponents("https://wa.me/$digits").apply {
            queryItems = listOf(NSURLQueryItem(name = "text", value = message))
            // URLComponents leaves "+" as is, and servers read a bare "+" as a space
            percentEncodedQuery = percentEncodedQuery?.replace("+", "%2B")
        }.URL

    @OptIn(ExperimentalForeignApi::class)
    actual fun shareText(text: String, title: String) {
        var presenter = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return
        while (true) presenter = presenter.presentedViewController ?: break

        val controller = UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
        if (title.isNotEmpty()) controller.setValue(title, forKey = "subject")

        // iPad shows the sheet as a popover and crashes when it has no anchor
        controller.popoverPresentationController?.let { popover ->
            popover.sourceView = presenter.view
            popover.sourceRect = CGRectMake(0.0, 0.0, 1.0, 1.0)
        }
        presenter.presentViewController(controller, animated = true, completion = null)
    }
}
