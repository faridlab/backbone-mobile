package id.startapp.presentation.screens.account

import com.arkivanov.decompose.ComponentContext
import id.startapp.domain.auth.entity.User
import id.startapp.presentation.navigation.AppNavigator
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.words.Language
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * A product's own content for the Account tab, given to `AccountContent.screen`. What the skeleton
 * opens from it goes on top, and Back returns to it.
 */
fun interface AccountOpener {
    fun open(componentContext: ComponentContext, account: AccountActions): ScreenContent
}

/** What the skeleton's Account does, for a product's content to offer. */
interface AccountActions {
    val navigator: AppNavigator

    /**
     * The signed-in user. Null for a guest, and also while the profile is read or when it could not
     * be; `navigator.isSignedIn` tells which.
     */
    val user: StateFlow<User?>

    /** `isSigningOut` and `signOutProblem` of the sign-out [signOut] starts. */
    val signOutState: StateFlow<AccountState>

    /** The language chosen in the app; null follows the device. */
    val language: StateFlow<Language?>

    /** Asks first, warning about unsent changes, then signs this device out. */
    fun signOut()

    fun openChangePassword()

    /** Opens one of `AccountContent.settings`; nothing happens for one the person may not see. */
    fun open(itemId: String)

    fun chooseLanguage(language: Language?)
}

internal fun accountActions(
    component: AccountComponent,
    navigator: AppNavigator,
    scope: CoroutineScope,
): AccountActions = object : AccountActions {
    private val main = component.main

    override val navigator = navigator
    override val user = main.state.map { it.user }.stateIn(scope, SharingStarted.Eagerly, main.currentState.user)
    override val signOutState = component.viewModel.state
    override val language = component.dependencies.words.choice

    override fun signOut() = component.viewModel.onIntent(AccountIntent.SignOut)

    override fun openChangePassword() = component.openChangePassword()

    override fun open(itemId: String) {
        val isOffered = main.currentState.settings.any { section -> section.items.any { it.id == itemId } }
        if (isOffered) component.open(itemId)
    }

    override fun chooseLanguage(language: Language?) = component.chooseLanguage(language)
}
