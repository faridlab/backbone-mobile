package id.startapp.presentation.screens.auth

import com.arkivanov.decompose.ComponentContext
import id.startapp.presentation.navigation.PendingAction
import id.startapp.presentation.screens.home.ScreenContent

/**
 * A product's own sign-in screen, given to `AppShell.signIn`. It takes the place of Login; the
 * skeleton's other sign-in screens stay, and open from [SignInRequest.links].
 *
 * [open] may be called again after process death. Keep view models in the context's instance keeper,
 * and register any back handling of the screen's own steps on the context's back handler.
 */
fun interface SignInOpener {
    fun open(componentContext: ComponentContext, request: SignInRequest): ScreenContent
}

/**
 * Why a product's sign-in screen is showing and how it ends.
 *
 * @property message why sign-in is showing, such as an expired session, as a key of the words table
 * @property notice what was just done on a screen that returned here, such as a password reset, as a
 * key of the words table
 * @property email the address that screen was about; empty otherwise
 * @property pending what a guest asked for and runs after signing in; null when nothing waits
 * @property links the skeleton's screens this one may open; null where one is switched off
 * @property onCancel leaves without signing in; null where there is nothing to go back to
 * @property onSignedIn says that a session now exists. Call it on the main thread, after signing in
 * through `LoginUseCase` or `AuthRepository`, which store the session and drop another person's local
 * data. A sign-up that signs in does the same. Calls after the first are ignored
 */
class SignInRequest(
    val message: String?,
    val notice: String?,
    val email: String,
    val pending: PendingAction?,
    val links: LoginLinks,
    val onCancel: (() -> Unit)?,
    val onSignedIn: () -> Unit,
)
