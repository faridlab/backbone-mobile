package id.startapp.presentation.util

import platform.UIKit.UIApplication
import platform.UIKit.UIViewController

/**
 * The controller to present over: the last one already on screen. One on its way out is passed over,
 * since UIKit ignores a presentation from it.
 */
internal fun topViewController(): UIViewController? {
    var top = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    while (true) top = top.presentedViewController?.takeUnless { it.beingDismissed } ?: return top
}
