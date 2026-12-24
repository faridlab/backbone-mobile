package id.startapp.presentation.screens.main

import id.startapp.application.usecases.auth.GetCurrentUserUseCase
import id.startapp.core.auth.hasPermission
import id.startapp.domain.auth.entity.User
import id.startapp.domain.types.Result
import id.startapp.presentation.screens.home.HomeEntry
import id.startapp.presentation.shell.AppTab
import id.startapp.presentation.shell.SettingsSection
import id.startapp.presentation.viewmodel.BaseViewModel
import id.startapp.presentation.viewmodel.UiEffect
import id.startapp.presentation.viewmodel.UiIntent
import id.startapp.presentation.viewmodel.UiState
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

data class MainState(
    val isLoading: Boolean = true,
    /** The signed-in user; null when the profile could not be read. */
    val user: User? = null,
    /** The Home entries the user may see. */
    val entries: List<HomeEntry> = emptyList(),
    /** The product's tabs the user may see. */
    val tabs: List<AppTab> = emptyList(),
    /** The product's settings the user may see; no section is empty. */
    val settings: List<SettingsSection> = emptyList(),
    val permissions: List<String>? = null,
) : UiState

sealed interface MainIntent : UiIntent

sealed interface MainEffect : UiEffect

/** Who is signed in, and what of the app they may see. */
class MainViewModel(
    private val allEntries: List<HomeEntry>,
    private val allTabs: List<AppTab>,
    private val getCurrentUser: GetCurrentUserUseCase,
    context: CoroutineContext = Dispatchers.Main.immediate,
    private val allSettings: List<SettingsSection> = emptyList(),
) : BaseViewModel<MainState, MainIntent, MainEffect>() {

    init {
        viewModelScope.launch(context) {
            // The profile route belongs to the host app and may not exist. Without it the grants
            // are unknown, which hides nothing: the server still checks every request.
            val user = (getCurrentUser() as? Result.Success)?.data
            val permissions = user?.permissions
            setState {
                copy(
                    isLoading = false,
                    user = user,
                    permissions = permissions,
                    entries = allEntries.filter { hasPermission(permissions, it.permission) },
                    tabs = allTabs.filter { isShown(permissions, it.permission) },
                    settings = allSettings
                        .map { section ->
                            section.copy(items = section.items.filter { isShown(permissions, it.permission) })
                        }
                        .filter { it.items.isNotEmpty() },
                )
            }
        }
    }

    /** A tab or settings item that asks for no permission is shown to everyone. */
    private fun isShown(permissions: List<String>?, needed: String?): Boolean =
        needed?.let { hasPermission(permissions, it) } ?: true

    override fun initialState() = MainState()

    override fun handleIntent(intent: MainIntent) = Unit
}
