package id.startapp.presentation.shell

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import id.startapp.presentation.screens.home.ScreenOpener

/** How many tabs a product can add. With the inbox on, that makes the five a bottom bar holds. */
private const val PRODUCT_TABS = 2

/**
 * How an app looks and what it adds to the skeleton. The default shows the skeleton as it is; a
 * product replaces the one Koin definition from its own module (see `docs/APP_LAYOUT.md`).
 *
 * @property tabs shown between Home and Account, in this order
 * @property onboarding intro pages shown once per device; none means no onboarding
 * @property inbox shows a tab with the person's notifications between the product's tabs and Account
 */
class AppShell(
    val brand: Brand = Brand(),
    val tabs: List<AppTab> = emptyList(),
    val onboarding: List<OnboardingPage> = emptyList(),
    val inbox: Boolean = false,
) {
    init {
        val builtIn = if (inbox) "Home, the inbox and Account" else "Home and Account"
        require(tabs.size <= PRODUCT_TABS) {
            "AppShell has ${tabs.size} tabs, but only $PRODUCT_TABS fit beside $builtIn. " +
                "Open the others from Home instead."
        }
        require(tabs.map { it.id }.toSet().size == tabs.size) {
            "AppShell tab ids must be unique: ${tabs.joinToString { it.id }}"
        }
    }
}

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

/**
 * One intro page. [title] and [body] are keys of the words table, or the text itself.
 *
 * @property picture drawn above the title
 */
data class OnboardingPage(
    val title: String,
    val body: String,
    val picture: (@Composable () -> Unit)? = null,
)
