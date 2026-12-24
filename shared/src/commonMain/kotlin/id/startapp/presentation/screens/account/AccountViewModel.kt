package id.startapp.presentation.screens.account

import id.startapp.application.usecases.auth.LogoutUseCase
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
    val isSigningOut: Boolean = false,
    val isSignedOut: Boolean = false,
    /** Why signing out left something behind, as a key of the words table. */
    val signOutProblem: String? = null,
) : UiState

sealed interface AccountIntent : UiIntent {
    data object SignOut : AccountIntent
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

    override fun initialState() = AccountState()

    override fun handleIntent(intent: AccountIntent) {
        if (currentState.isSigningOut) return
        when (intent) {
            AccountIntent.SignOut -> {
                val unsent = pendingChanges()
                if (unsent > 0) setState { copy(unsentChanges = unsent) } else signOut()
            }
            AccountIntent.ConfirmSignOut -> signOut()
            AccountIntent.CancelSignOut -> setState { copy(unsentChanges = null) }
        }
    }

    private fun signOut() {
        setState { copy(isSigningOut = true, unsentChanges = null) }
        viewModelScope.launch(context) {
            // The session is gone even when this reports an error; only local data may remain.
            val failed = logout() is Result.Error
            setState {
                copy(
                    isSignedOut = true,
                    signOutProblem = "account.sign_out_incomplete".takeIf { failed },
                )
            }
        }
    }
}
