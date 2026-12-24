package id.startapp.presentation.screens.main

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.application.usecases.auth.GetCurrentUserUseCase
import id.startapp.domain.auth.entity.User
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.screens.home.HomeEntry
import id.startapp.presentation.screens.home.ScreenOpener
import id.startapp.presentation.shell.AppTab
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val TODOS = HomeEntry("todos", "Todos", "todo:read")
private val USERS = HomeEntry("users", "Users", "user:read")

private val NO_SCREEN = ScreenOpener { _, _, _, _ -> error("not opened in this test") }
private val TODO_TAB = AppTab("todos", "Todos", Icons.Default.Home, NO_SCREEN, permission = "todo:read")
private val OPEN_TAB = AppTab("news", "News", Icons.Default.Home, NO_SCREEN)

class MainViewModelTest {

    private val repository = FakeAuthRepository()

    private fun grant(permissions: List<String>?) {
        repository.getCurrentUserResult = Result.Success(
            User(id = "1", username = "me", email = "me@example.com", permissions = permissions)
        )
    }

    private fun viewModel() = MainViewModel(
        allEntries = listOf(TODOS, USERS),
        allTabs = listOf(TODO_TAB, OPEN_TAB),
        getCurrentUser = GetCurrentUserUseCase(repository),
        context = Dispatchers.Unconfined,
    )

    @Test
    fun `only the permitted entries and tabs are shown`() {
        grant(listOf("todo:*"))

        val state = viewModel().currentState

        assertEquals(listOf(TODOS), state.entries)
        assertEquals(listOf(TODO_TAB, OPEN_TAB), state.tabs)
        assertEquals("me@example.com", state.user?.email)
    }

    @Test
    fun `an empty grant list leaves only the tabs that need no permission`() {
        grant(emptyList())

        val state = viewModel().currentState

        assertTrue(state.entries.isEmpty())
        assertEquals(listOf(OPEN_TAB), state.tabs)
    }

    @Test
    fun `a missing profile route hides nothing`() {
        repository.getCurrentUserResult = Result.Error(NetworkError.NotFound("/api/v1/auth/me"))

        val state = viewModel().currentState

        assertEquals(listOf(TODOS, USERS), state.entries)
        assertEquals(listOf(TODO_TAB, OPEN_TAB), state.tabs)
        assertNull(state.user)
        assertEquals(false, state.isLoading)
    }
}
