package id.startapp.presentation.screens.account

import id.startapp.application.usecases.auth.ChangePasswordUseCase
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.infrastructure.repository.FakeKeyValueStorage
import id.startapp.infrastructure.sync.SyncTestBed
import id.startapp.infrastructure.sync.syncViewModel
import id.startapp.presentation.appearance.Appearance
import id.startapp.presentation.shell.AppShell
import id.startapp.presentation.words.Words
import kotlinx.coroutines.Dispatchers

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
