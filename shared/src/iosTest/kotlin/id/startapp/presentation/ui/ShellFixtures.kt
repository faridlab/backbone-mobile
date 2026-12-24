package id.startapp.presentation.ui

import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.resume
import id.startapp.application.usecases.auth.CompleteMfaLoginUseCase
import id.startapp.application.usecases.auth.EnrolAtSignInUseCase
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.application.usecases.auth.GetCurrentUserUseCase
import id.startapp.application.usecases.auth.LoginUseCase
import id.startapp.application.usecases.auth.LogoutUseCase
import id.startapp.presentation.root.Session
import id.startapp.presentation.screens.account.AccountViewModel
import id.startapp.presentation.screens.account.accountDependencies
import id.startapp.presentation.screens.auth.AuthDependencies
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.home.ScreenOpener
import id.startapp.presentation.screens.login.LoginViewModel
import id.startapp.presentation.screens.main.MainComponent
import id.startapp.presentation.screens.main.MainDependencies
import id.startapp.presentation.screens.main.MainViewModel
import id.startapp.presentation.shell.AppTab
import id.startapp.presentation.shell.AuthOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf

/** The tabs as a guest has them, with [page] as Home. */
internal fun guestShell(
    tabs: List<AppTab>,
    page: ScreenOpener,
    covers: Map<String, ScreenOpener> = emptyMap(),
    back: BackDispatcher = BackDispatcher(),
): MainComponent {
    val repository = FakeAuthRepository()
    val lifecycle = LifecycleRegistry()
    val auth = AuthDependencies(
        AuthOptions(),
        loginViewModel = { message ->
            LoginViewModel(
                LoginUseCase(repository),
                CompleteMfaLoginUseCase(repository),
                EnrolAtSignInUseCase(repository),
                message,
                Dispatchers.Unconfined,
            )
        },
        formViewModel = { _, _, _ -> error("No test here opens a form") },
    )
    val component = MainComponent(
        componentContext = DefaultComponentContext(lifecycle, backHandler = back),
        dependencies = MainDependencies(
            home = HomeResources(),
            homeScreen = page,
            tabs = tabs,
            covers = covers,
            auth = auth,
            viewModel = {
                MainViewModel(
                    emptyList(),
                    tabs,
                    GetCurrentUserUseCase(repository),
                    Dispatchers.Unconfined,
                    loadsAtStart = false,
                )
            },
            accountViewModel = {
                AccountViewModel(LogoutUseCase(repository), { 0 }, Dispatchers.Unconfined)
            },
            account = accountDependencies(),
        ),
        isOnline = flowOf(true),
        onSignedOut = {},
        context = Dispatchers.Unconfined,
        sessionLink = MainComponent.SessionLink(Session(signedIn = false)),
    )
    lifecycle.resume()
    return component
}
