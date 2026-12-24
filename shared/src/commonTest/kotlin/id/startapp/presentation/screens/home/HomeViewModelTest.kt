package id.startapp.presentation.screens.home

import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.application.usecases.auth.GetCurrentUserUseCase
import id.startapp.application.usecases.auth.LogoutUseCase
import id.startapp.domain.auth.entity.User
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val TODOS = HomeEntry("todos", "Todos", "todo:read")
private val USERS = HomeEntry("users", "Users", "user:read")

class HomeViewModelTest {

    private val repository = FakeAuthRepository()
    private var unsent = 0L

    private fun grant(permissions: List<String>?) {
        repository.getCurrentUserResult = Result.Success(
            User(id = "1", username = "me", email = "me@example.com", permissions = permissions)
        )
    }

    private fun viewModel() = HomeViewModel(
        allEntries = listOf(TODOS, USERS),
        getCurrentUser = GetCurrentUserUseCase(repository),
        logout = LogoutUseCase(repository),
        pendingChanges = { unsent },
        context = Dispatchers.Unconfined,
    )

    @Test
    fun `only the permitted entries are listed`() {
        grant(listOf("todo:*"))

        assertEquals(listOf(TODOS), viewModel().currentState.entries)
    }

    @Test
    fun `an empty grant list lists nothing`() {
        grant(emptyList())

        assertTrue(viewModel().currentState.entries.isEmpty())
    }

    @Test
    fun `a missing profile route hides nothing`() {
        repository.getCurrentUserResult = Result.Error(NetworkError.NotFound("/api/v1/auth/me"))

        val state = viewModel().currentState

        assertEquals(listOf(TODOS, USERS), state.entries)
        assertEquals(false, state.isLoading)
    }

    @Test
    fun `sign out goes straight through when everything was sent`() {
        val vm = viewModel()

        vm.onIntent(HomeIntent.SignOut)

        assertTrue(vm.currentState.isSignedOut)
        assertNull(vm.currentState.signOutProblem)
    }

    @Test
    fun `unsent changes are warned about first`() {
        unsent = 3
        val vm = viewModel()

        vm.onIntent(HomeIntent.SignOut)
        assertEquals(3, vm.currentState.unsentChanges)
        assertEquals(false, vm.currentState.isSignedOut)

        vm.onIntent(HomeIntent.CancelSignOut)
        assertNull(vm.currentState.unsentChanges)
        assertEquals(false, vm.currentState.isSignedOut)

        vm.onIntent(HomeIntent.SignOut)
        vm.onIntent(HomeIntent.ConfirmSignOut)
        assertTrue(vm.currentState.isSignedOut)
    }

    @Test
    fun `data that could not be removed is reported`() {
        repository.logoutResult = Result.Error(NetworkError.DatabaseError())
        val vm = viewModel()

        vm.onIntent(HomeIntent.SignOut)

        assertTrue(vm.currentState.isSignedOut)
        assertNotNull(vm.currentState.signOutProblem)
    }
}
