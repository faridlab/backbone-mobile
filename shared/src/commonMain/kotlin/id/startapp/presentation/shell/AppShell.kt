package id.startapp.presentation.shell

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import id.startapp.presentation.screens.home.ScreenOpener

/** Tabs on screen at most, the built-in ones included. */
private const val MAX_TABS = 4

/** Home and Account. */
private const val BUILT_IN_TABS = 2

/**
 * How an app looks and what it adds to the skeleton. The default shows the skeleton as it is; a
 * product replaces the one Koin definition from its own module (see `docs/APP_LAYOUT.md`).
 *
 * @property tabs shown between Home and Account, in this order
 * @property onboarding intro pages shown once per device; none means no onboarding
 * @property auth which screens Login leads to
 */
class AppShell(
    val brand: Brand = Brand(),
    val tabs: List<AppTab> = emptyList(),
    val onboarding: List<OnboardingPage> = emptyList(),
    val auth: AuthOptions = AuthOptions(),
) {
    init {
        val room = MAX_TABS - BUILT_IN_TABS
        require(tabs.size <= room) {
            "AppShell has ${tabs.size} tabs, but only $room fit beside Home and Account. " +
                "Open the others from Home instead."
        }
        require(tabs.map { it.id }.toSet().size == tabs.size) {
            "AppShell tab ids must be unique: ${tabs.joinToString { it.id }}"
        }
    }
}

/**
 * @property register offers sign-up and email verification. Switch it on only where the backend's
 * sign-up policy allows registration, which it does not until somebody sets it.
 * @property passwordReset offers "Forgot password"
 * @property termsUrl the terms a person accepts by signing up, linked from the sign-up screen
 */
class AuthOptions(
    val register: Boolean = false,
    val passwordReset: Boolean = true,
    val termsUrl: String? = null,
)

/**
 * @property name shown while the app starts
 * @property logo drawn above the name while the app starts
 * @property lightColors replaces the skeleton's light colours
 * @property darkColors replaces the skeleton's dark colours
 */
class Brand(
    val name: String = "Backbone",
    val logo: (@Composable () -> Unit)? = null,
    val lightColors: ColorScheme? = null,
    val darkColors: ColorScheme? = null,
)

/**
 * One tab of the product's own.
 *
 * @property id unique among the tabs, and kept in the saved navigation state
 * @property label a key of the words table, or the text itself
 * @property screen builds what the tab shows, the first time it is selected
 * @property permission what the user needs to see the tab, such as `todo:read`; null shows it to all
 */
class AppTab(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val screen: ScreenOpener,
    val permission: String? = null,
)

/** One intro page. [title] and [body] are keys of the words table, or the text itself. */
data class OnboardingPage(val title: String, val body: String)
