package id.startapp.presentation.shell

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import id.startapp.domain.auth.entity.User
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
 * @property account what the Account tab shows of the product's
 */
class AppShell(
    val brand: Brand = Brand(),
    val tabs: List<AppTab> = emptyList(),
    val onboarding: List<OnboardingPage> = emptyList(),
    val account: AccountContent = AccountContent(),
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
 * What a product adds to the Account tab, or takes off it.
 *
 * @property profileRows what is shown about the user below the name and email
 * @property settings the product's own sections, in this order
 * @property aboutLinks pages linked under About, such as the terms
 * @property showAppearance whether light and dark are offered
 * @property showLanguage whether the language is offered
 */
class AccountContent(
    val profileRows: (User) -> List<ProfileRow> = { emptyList() },
    val settings: List<SettingsSection> = emptyList(),
    val aboutLinks: List<AboutLink> = emptyList(),
    val showAppearance: Boolean = true,
    val showLanguage: Boolean = true,
) {
    init {
        val items = settings.flatMap { it.items }
        require(items.map { it.id }.toSet().size == items.size) {
            "Settings item ids must be unique: ${items.joinToString { it.id }}"
        }
    }
}

/** One line about the user. [label] is a key of the words table, or the text itself. */
data class ProfileRow(val label: String, val value: String)

/** A heading on Account and what is under it. [title] is a key of the words table, or the text itself. */
data class SettingsSection(val title: String, val items: List<SettingsItem>)

/**
 * One line on Account that opens a screen of the product's.
 *
 * @property id unique among all items, and kept in the saved navigation state
 * @property label a key of the words table, or the text itself
 * @property screen builds the screen; its `onClose` returns to Account
 * @property permission what the user needs to see the item; null shows it to all
 */
data class SettingsItem(
    val id: String,
    val label: String,
    val screen: ScreenOpener,
    val permission: String? = null,
)

/** A page Account opens in the browser. [label] is a key of the words table, or the text itself. */
data class AboutLink(val label: String, val url: String)

/** One intro page. [title] and [body] are keys of the words table, or the text itself. */
data class OnboardingPage(val title: String, val body: String)
