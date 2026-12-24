package id.startapp.presentation.navigation

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

/** The ids [AppNavigator.selectTab] takes for the skeleton's own tabs. A product tab's id wins over these. */
object TabIds {
    const val HOME = "home"
    const val INBOX = "inbox"
    const val ACCOUNT = "account"
}

/**
 * Something a person asked for that needs a session, kept while they sign in. It is saved with the
 * app's state, so it holds ids and choices only: never a password, a token or anything else that
 * should not be on disk.
 *
 * @property name what to do, in the product's own words
 * @property args what to do it with
 */
@Serializable
data class PendingAction(val name: String, val args: Map<String, String> = emptyMap())

/** Asks for a session where an app lets guests in. Where sign-in comes first, there always is one. */
interface SessionGate {
    val isSignedIn: StateFlow<Boolean>

    /** Opens sign-in over the current screen; nothing happens when somebody is signed in. */
    fun signIn()

    /**
     * Hands [pending] to `AppShell.onPendingAction`: at once when signed in, otherwise once after the
     * person has signed in. Leaving sign-in without doing so drops it.
     */
    fun withSession(pending: PendingAction)
}

/** How a screen moves around the app. Every [id.startapp.presentation.screens.home.ScreenOpener] gets one. */
interface AppNavigator : SessionGate {
    /**
     * Shows a full screen above the tabs and the bar or rail. One that is open already, with the
     * same [id], comes to the top instead of opening twice.
     *
     * @param screen a key of `AppShell.covers`
     * @param id which record the screen is about. It is saved with the app's state, so it must never
     * hold a password, a token or anything else that should not be on disk
     */
    fun cover(screen: String, id: String)

    /** Closes the top full screen; nothing happens when there is none. */
    fun closeCover()

    /** Closes every full screen and shows a tab. A tab the person cannot see is not shown. */
    fun selectTab(id: String)
}
