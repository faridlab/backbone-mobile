package id.startapp.presentation.screens.account

import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.resume
import id.startapp.application.usecases.auth.ChangePasswordUseCase
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.application.usecases.auth.GetCurrentUserUseCase
import id.startapp.application.usecases.auth.LogoutUseCase
import id.startapp.domain.auth.entity.User
import id.startapp.domain.types.Result
import id.startapp.infrastructure.repository.FakeKeyValueStorage
import id.startapp.infrastructure.sync.SyncTestBed
import id.startapp.infrastructure.sync.syncViewModel
import id.startapp.presentation.appearance.Appearance
import id.startapp.presentation.navigation.AppNavigator
import id.startapp.presentation.navigation.PendingAction
import id.startapp.presentation.screens.main.MainViewModel
import id.startapp.presentation.shell.AppShell
import id.startapp.presentation.words.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow

/** What the Account tab needs; the database is only opened by a test that shows the tab. */
fun accountDependencies(
    shell: AppShell = AppShell(),
    words: Words = Words(FakeKeyValueStorage()),
    appearance: Appearance = Appearance(FakeKeyValueStorage()),
    twoFactorViewModel: (() -> TwoFactorViewModel)? = null,
) = AccountDependencies(
    shell = shell,
    words = words,
    appearance = appearance,
    syncViewModel = { SyncTestBed().syncViewModel() },
    changePasswordViewModel = {
        ChangePasswordViewModel(ChangePasswordUseCase(FakeAuthRepository()), Dispatchers.Unconfined)
    },
    twoFactorViewModel = twoFactorViewModel,
    version = "1.2.3",
)

object NoNavigator : AppNavigator {
    override val isSignedIn = MutableStateFlow(true)
    override fun signIn() = Unit
    override fun withSession(pending: PendingAction) = Unit
    override fun cover(screen: String, id: String) = Unit
    override fun closeCover() = Unit
    override fun selectTab(id: String) = Unit
}

/** The Account tab of somebody signed in. */
fun accountComponent(shell: AppShell, repository: FakeAuthRepository): AccountComponent {
    repository.getCurrentUserResult = Result.Success(User(id = "1", username = "me", email = "me@example.com"))
    val lifecycle = LifecycleRegistry()
    val main = MainViewModel(
        emptyList(),
        emptyList(),
        GetCurrentUserUseCase(repository),
        Dispatchers.Unconfined,
        allSettings = shell.account.settings,
    )
    val component = AccountComponent(
        componentContext = DefaultComponentContext(lifecycle),
        main = main,
        viewModel = AccountViewModel(LogoutUseCase(repository), { 0 }, Dispatchers.Unconfined),
        dependencies = accountDependencies(shell = shell),
        navigator = NoNavigator,
        context = Dispatchers.Unconfined,
    )
    lifecycle.resume()
    return component
}
