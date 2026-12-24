package id.startapp.presentation.navigation

/** The ids [AppNavigator.selectTab] takes for the skeleton's own tabs. A product tab's id wins over these. */
object TabIds {
    const val HOME = "home"
    const val INBOX = "inbox"
    const val ACCOUNT = "account"
}

/** How a screen moves around the app. Every [id.startapp.presentation.screens.home.ScreenOpener] gets one. */
interface AppNavigator {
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
