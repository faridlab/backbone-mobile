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

    private fun AccountViewModel.signOut() {
        onIntent(AccountIntent.SignOut)
        onIntent(AccountIntent.ConfirmSignOut)
    }

    @Test
    fun `sign out asks first where everything was sent`() {
        val vm = viewModel()

        vm.onIntent(AccountIntent.SignOut)
        assertTrue(vm.currentState.isConfirmingSignOut)
        assertEquals(0, repository.logoutCallCount)

        vm.onIntent(AccountIntent.CancelSignOut)
        assertEquals(false, vm.currentState.isConfirmingSignOut)
        assertEquals(false, vm.currentState.isSignedOut)

        vm.signOut()

        assertTrue(vm.currentState.isSignedOut)
        assertEquals(false, vm.currentState.isConfirmingSignOut)
        assertNull(vm.currentState.signOutProblem)
    }

    @Test
    fun `unsent changes are warned about first`() {
        unsent = 3
        val vm = viewModel()

        vm.onIntent(AccountIntent.SignOut)
        assertEquals(3, vm.currentState.unsentChanges)
        // One question, not two.
        assertEquals(false, vm.currentState.isConfirmingSignOut)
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

        vm.signOut()

        assertTrue(vm.currentState.isSignedOut)
        assertNotNull(vm.currentState.signOutProblem)
    }

    @Test
    fun `sign out ends this device only`() {
        viewModel().signOut()

        assertEquals(1, repository.logoutCallCount)
        assertEquals(0, repository.endAllSessionsCallCount)
    }

    @Test
    fun `signing out everywhere asks first`() {
        val vm = viewModel()

        vm.onIntent(AccountIntent.SignOutEverywhere)
        assertTrue(vm.currentState.isConfirmingEverywhere)
        assertEquals(0, repository.endAllSessionsCallCount)

        vm.onIntent(AccountIntent.CancelSignOut)
        assertEquals(false, vm.currentState.isConfirmingEverywhere)
        assertEquals(false, vm.currentState.isSignedOut)

        vm.onIntent(AccountIntent.SignOutEverywhere)
        vm.onIntent(AccountIntent.ConfirmEverywhere)

        assertTrue(vm.currentState.isSignedOut)
        assertNull(vm.currentState.signOutProblem)
        assertEquals(1, repository.endAllSessionsCallCount)
        assertEquals(1, repository.logoutCallCount)
    }

    @Test
    fun `signing out everywhere still warns about unsent changes`() {
        unsent = 2
        val vm = viewModel()

        vm.onIntent(AccountIntent.SignOutEverywhere)
        vm.onIntent(AccountIntent.ConfirmEverywhere)
        assertEquals(2, vm.currentState.unsentChanges)
        assertEquals(0, repository.endAllSessionsCallCount)

        vm.onIntent(AccountIntent.ConfirmSignOut)

        assertTrue(vm.currentState.isSignedOut)
        assertEquals(1, repository.endAllSessionsCallCount)
    }

    @Test
    fun `an unconfirmed sign out everywhere signs nobody out`() {
        repository.endAllSessionsResult = Result.Error(NetworkError.ConnectivityError())
        val vm = viewModel()

        vm.onIntent(AccountIntent.SignOutEverywhere)
        vm.onIntent(AccountIntent.ConfirmEverywhere)

        assertEquals(false, vm.currentState.isSignedOut)
        assertEquals(false, vm.currentState.isSigningOut)
        assertTrue(vm.currentState.everywhereFailed)
        assertEquals(0, repository.logoutCallCount)

        // The plain sign out afterwards ends this device only.
        vm.signOut()
        assertTrue(vm.currentState.isSignedOut)
        assertEquals(1, repository.endAllSessionsCallCount)
    }

    @Test
    fun `a session that had already ended is signed out here and said to be unconfirmed elsewhere`() {
        repository.endAllSessionsResult = Result.Error(NetworkError.Unauthorized())
        val vm = viewModel()

        vm.onIntent(AccountIntent.SignOutEverywhere)
        vm.onIntent(AccountIntent.ConfirmEverywhere)

        assertTrue(vm.currentState.isSignedOut)
        assertEquals(1, repository.logoutCallCount)
        assertEquals("security.everywhere_unconfirmed", vm.currentState.signOutProblem)
    }
}
