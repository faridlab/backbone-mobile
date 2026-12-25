package id.startapp.presentation.util

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberInAppBrowser(): InAppBrowser {
    val context = LocalContext.current
    return remember(context) { CustomTabBrowser(context) }
}

private class CustomTabBrowser(private val context: Context) : InAppBrowser {

    override fun open(url: String): Boolean {
        if (!isWebAddress(url)) return false
        return try {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, Uri.parse(url))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    override fun close() {
        // An activity in front has no tab over it.
        val activity = context.activity()?.takeUnless { it.hasWindowFocus() } ?: return
        activity.startActivity(returnTo(activity, activity.javaClass))
    }
}

/** Brings [activity] back as it was and removes what was opened over it, such as a browser tab. */
fun returnTo(context: Context, activity: Class<out Activity>): Intent =
    Intent(context, activity).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
