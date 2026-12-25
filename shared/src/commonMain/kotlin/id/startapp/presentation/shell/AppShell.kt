package id.startapp.presentation.shell

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import id.startapp.domain.auth.entity.User
import id.startapp.presentation.navigation.AppNavigator
import id.startapp.presentation.navigation.PendingAction
import id.startapp.presentation.screens.account.AccountOpener
import id.startapp.presentation.screens.auth.SignInOpener
import id.startapp.presentation.screens.home.ScreenOpener
import kotlinx.coroutines.flow.Flow

/** How many tabs a product can add. With the inbox on, that makes the five a bottom bar holds. */
private const val PRODUCT_TABS = 2

/** Who may see the app. */
enum class Access {
    /** Nothing shows before signing in. */
    SignInFirst,

    /** Guests get the tabs too, and are asked to sign in only for what needs a session. */
    Guest,
}

/**
 * How an app looks and what it adds to the skeleton. The default shows the skeleton as it is; a
 * product replaces the one Koin definition from its own module (see `docs/APP_LAYOUT.md`).
 *
 * @property tabs shown between Home and Account, in this order
 * @property home replaces what the Home tab shows; null keeps the list of registered resources
 * @property covers full screens shown above the tabs, by the name `AppNavigator.cover` opens them with.
 * The names are kept in the saved navigation state
 * @property onboarding intro pages shown once per device; none means no onboarding
 * @property inbox shows a tab with the person's notifications between the product's tabs and Account
 * @property account what the Account tab shows of the product's
 * @property auth which screens Login leads to
 * @property signIn replaces the sign-in screen, both where it comes first and over a guest's screen;
 * null keeps the skeleton's
 * @property access whether guests may use the app
 * @property onPendingAction does what a screen asked the session gate for. It runs on the main thread
 * and the navigator it gets is the app's
 * @property onSessionEnded resets what the product holds in memory about the person, such as a badge's
 * count or a store. It runs on the main thread after a sign-out or an ended session, before the tabs
 * are built again and before anyone else can sign in
 */
@Suppress("LongParameterList") // Everything a product sets, each with a default and passed by name.
class AppShell(
    val brand: Brand = Brand(),
    val tabs: List<AppTab> = emptyList(),
    val onboarding: List<OnboardingPage> = emptyList(),
    val inbox: Boolean = false,
    val account: AccountContent = AccountContent(),
    val auth: AuthOptions = AuthOptions(),
    val signIn: SignInOpener? = null,
    val home: ScreenOpener? = null,
    val covers: Map<String, ScreenOpener> = emptyMap(),
    val access: Access = Access.SignInFirst,
    val onPendingAction: (PendingAction, AppNavigator) -> Unit = { _, _ -> },
    val onSessionEnded: () -> Unit = {},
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
 * One tab of the product's own.
 *
 * @property id unique among the tabs, and kept in the saved navigation state
 * @property label a key of the words table, or the text itself
 * @property icon the tab's icon
 * @property selectedIcon the icon while the tab is selected; [icon] unless given
 * @property screen builds what the tab shows, the first time it is selected
 * @property permission what the user needs to see the tab, such as `todo:read`; null shows it to all
 * @property badge a number shown on the tab while it is above zero. A number about somebody's data is
 * set back by `AppShell.onSessionEnded`; the skeleton cannot know what it counts
 */
class AppTab(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val screen: ScreenOpener,
    val permission: String? = null,
    val badge: Flow<Int>? = null,
    val selectedIcon: ImageVector = icon,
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

/**
 * What a product adds to the Account tab, or takes off it.
 *
 * @property profileRows what is shown about the user below the name and email
 * @property settings the product's own sections, in this order
 * @property aboutLinks pages linked under About, such as the terms
 * @property showAppearance whether light and dark are offered
 * @property showLanguage whether the language is offered
 * @property twoFactorPath where the service mounts its two-factor routes below its address, such as
 * `api/v1/me` for `/api/v1/me/mfa`; null leaves two-factor sign-in off Account
 * @property showSignOutEverywhere whether signing out on every device is offered
 * @property showSync whether the state of synchronisation and "Sync now" are shown
 * @property screen replaces the tab's own content; null keeps the skeleton's list. The rows, links and
 * switches above describe that list, so a replaced screen draws its own
 */
@Suppress("LongParameterList") // Everything a product sets, each with a default and passed by name.
class AccountContent(
    val profileRows: (User) -> List<ProfileRow> = { emptyList() },
    val settings: List<SettingsSection> = emptyList(),
    val aboutLinks: List<AboutLink> = emptyList(),
    val showAppearance: Boolean = true,
    val showLanguage: Boolean = true,
    val twoFactorPath: String? = null,
    val showSignOutEverywhere: Boolean = true,
    val showSync: Boolean = true,
    val screen: AccountOpener? = null,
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
 * @property showToGuest offers the item also to someone who is not signed in, where guests are let in
 */
data class SettingsItem(
    val id: String,
    val label: String,
    val screen: ScreenOpener,
    val permission: String? = null,
    val showToGuest: Boolean = false,
)

/** A page Account opens in the browser. [label] is a key of the words table, or the text itself. */
data class AboutLink(val label: String, val url: String)
