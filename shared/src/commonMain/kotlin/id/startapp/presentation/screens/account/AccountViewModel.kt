package id.startapp.presentation.screens.account

import id.startapp.application.usecases.auth.LogoutUseCase
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.viewmodel.BaseViewModel
import id.startapp.presentation.viewmodel.UiEffect
import id.startapp.presentation.viewmodel.UiIntent
import id.startapp.presentation.viewmodel.UiState
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

data class AccountState(
    /** Set while the user is asked whether to sign out although changes were not sent. */
    val unsentChanges: Long? = null,
    /** Set while the user is asked whether to sign out, where nothing is unsent. */
    val isConfirmingSignOut: Boolean = false,
    val isSigningOut: Boolean = false,
    /** Set while the user is asked whether to sign out on every device. */
    val isConfirmingEverywhere: Boolean = false,
    /** The server did not confirm that it signed out every device, so this one is still signed in. */
    val everywhereFailed: Boolean = false,
    val isSignedOut: Boolean = false,
    /** Why signing out left something behind, as a key of the words table. */
    val signOutProblem: String? = null,
) : UiState

sealed interface AccountIntent : UiIntent {
    data object SignOut : AccountIntent
    data object SignOutEverywhere : AccountIntent

    /** Yes to "on every device"; unsent changes are warned about next. */
    data object ConfirmEverywhere : AccountIntent
    data object ConfirmSignOut : AccountIntent
    data object CancelSignOut : AccountIntent
}

sealed interface AccountEffect : UiEffect

/**
 * @param pendingChanges How many local changes were not sent to the server yet
 */
class AccountViewModel(
    private val logout: LogoutUseCase,
    private val pendingChanges: () -> Long,
    private val context: CoroutineContext = Dispatchers.Main.immediate,
) : BaseViewModel<AccountState, AccountIntent, AccountEffect>() {

    /** What the sign-out being asked about ends. */
    private var everywhere = false

    override fun initialState() = AccountState()

    override fun handleIntent(intent: AccountIntent) {
        if (currentState.isSigningOut) return
        when (intent) {
            AccountIntent.SignOut -> {
                everywhere = false
                // The warning about unsent changes asks the same, so it is never both.
                warnOr { setState { copy(isConfirmingSignOut = true, everywhereFailed = false) } }
            }
            AccountIntent.SignOutEverywhere -> setState {
                copy(isConfirmingEverywhere = true, everywhereFailed = false)
            }
            AccountIntent.ConfirmEverywhere -> {
                everywhere = true
                setState { copy(isConfirmingEverywhere = false) }
                warnOr(::signOut)
            }
            AccountIntent.ConfirmSignOut -> signOut()
            AccountIntent.CancelSignOut ->
                setState { copy(unsentChanges = null, isConfirmingSignOut = false, isConfirmingEverywhere = false) }
        }
    }

    private fun warnOr(otherwise: () -> Unit) {
        val unsent = pendingChanges()
        if (unsent > 0) setState { copy(unsentChanges = unsent) } else otherwise()
    }

    private fun signOut() {
        setState {
            copy(isSigningOut = true, unsentChanges = null, isConfirmingSignOut = false, everywhereFailed = false)
        }
        viewModelScope.launch(context) {
            var unconfirmed: String? = null
            if (everywhere) {
                val ended = logout.endAllSessions()
                if (ended is Result.Error) {
                    if (ended.error !is NetworkError.Unauthorized) {
                        setState { copy(isSigningOut = false, everywhereFailed = true) }
                        return@launch
                    }
                    // This session is over already, so this device is cleared as was asked.
                    unconfirmed = "security.everywhere_unconfirmed"
                }
            }
            // The session is gone even when this reports an error; only local data may remain.
            val failed = logout() is Result.Error
            setState {
                copy(
                    isSignedOut = true,
                    signOutProblem = if (failed) "account.sign_out_incomplete" else unconfirmed,
                )
            }
        }
    }
}
