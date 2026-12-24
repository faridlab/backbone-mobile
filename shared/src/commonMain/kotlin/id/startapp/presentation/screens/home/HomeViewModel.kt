package id.startapp.presentation.screens.home

import id.startapp.application.usecases.auth.GetCurrentUserUseCase
import id.startapp.application.usecases.auth.LogoutUseCase
import id.startapp.core.auth.hasPermission
import id.startapp.domain.types.Result
import id.startapp.presentation.viewmodel.BaseViewModel
import id.startapp.presentation.viewmodel.UiEffect
import id.startapp.presentation.viewmodel.UiIntent
import id.startapp.presentation.viewmodel.UiState
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

data class HomeState(
    val isLoading: Boolean = true,
    /** The entries the user may see. */
    val entries: List<HomeEntry> = emptyList(),
    val permissions: List<String>? = null,
    /** Set while the user is asked whether to sign out although changes were not sent. */
    val unsentChanges: Long? = null,
    val isSigningOut: Boolean = false,
    val isSignedOut: Boolean = false,
    /** Why signing out left something behind. */
    val signOutProblem: String? = null,
) : UiState

sealed interface HomeIntent : UiIntent {
    data object SignOut : HomeIntent
    data object ConfirmSignOut : HomeIntent
    data object CancelSignOut : HomeIntent
}

sealed interface HomeEffect : UiEffect

/**
 * @param pendingChanges How many local changes were not sent to the server yet
 */
class HomeViewModel(
    private val allEntries: List<HomeEntry>,
    private val getCurrentUser: GetCurrentUserUseCase,
    private val logout: LogoutUseCase,
    private val pendingChanges: () -> Long,
    private val context: CoroutineContext = Dispatchers.Main.immediate,
) : BaseViewModel<HomeState, HomeIntent, HomeEffect>() {

    init {
        viewModelScope.launch(context) {
            // The profile route belongs to the host app and may not exist. Without it the grants
            // are unknown, which hides nothing: the server still checks every request.
            val permissions = (getCurrentUser() as? Result.Success)?.data?.permissions
            setState {
                copy(
                    isLoading = false,
                    permissions = permissions,
                    entries = allEntries.filter { hasPermission(permissions, it.permission) },
                )
            }
        }
    }

    override fun initialState() = HomeState()

    override fun handleIntent(intent: HomeIntent) {
        if (currentState.isSigningOut) return
        when (intent) {
            HomeIntent.SignOut -> {
                val unsent = pendingChanges()
                if (unsent > 0) setState { copy(unsentChanges = unsent) } else signOut()
            }
            HomeIntent.ConfirmSignOut -> signOut()
            HomeIntent.CancelSignOut -> setState { copy(unsentChanges = null) }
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
                    signOutProblem = "Signed out, but some data could not be removed from this device."
                        .takeIf { failed },
                )
            }
        }
    }
}
