package id.startapp.presentation.screens.account

import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.application.usecases.auth.LogoutUseCase
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountViewModelTest {

    private val repository = FakeAuthRepository()
    private var unsent = 0L

    private fun viewModel() = AccountViewModel(
        logout = LogoutUseCase(repository),
        pendingChanges = { unsent },
        context = Dispatchers.Unconfined,
    )

    @Test
    fun `sign out goes straight through when everything was sent`() {
        val vm = viewModel()

        vm.onIntent(AccountIntent.SignOut)

        assertTrue(vm.currentState.isSignedOut)
        assertNull(vm.currentState.signOutProblem)
    }

    @Test
    fun `unsent changes are warned about first`() {
        unsent = 3
        val vm = viewModel()

        vm.onIntent(AccountIntent.SignOut)
        assertEquals(3, vm.currentState.unsentChanges)
        assertEquals(false, vm.currentState.isSignedOut)

        vm.onIntent(AccountIntent.CancelSignOut)
        assertNull(vm.currentState.unsentChanges)
        assertEquals(false, vm.currentState.isSignedOut)

        vm.onIntent(AccountIntent.SignOut)
        vm.onIntent(AccountIntent.ConfirmSignOut)
        assertTrue(vm.currentState.isSignedOut)
    }

    @Test
    fun `data that could not be removed is reported`() {
        repository.logoutResult = Result.Error(NetworkError.DatabaseError())
        val vm = viewModel()

        vm.onIntent(AccountIntent.SignOut)

        assertTrue(vm.currentState.isSignedOut)
        assertNotNull(vm.currentState.signOutProblem)
    }
}
