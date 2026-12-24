package id.startapp.presentation.resource

import id.startapp.core.viewmodel.CrudListIntent
import id.startapp.domain.types.NetworkError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ResourceListDetailTest {

    private fun TestScope.list(repository: NoteRepository, searchable: Boolean = true) = ResourceListViewModel(
        noteResource(repository, searchable),
        StandardTestDispatcher(testScheduler),
    ).also {
        it.onIntent(CrudListIntent.Load)
        advanceUntilIdle()
    }

    private fun TestScope.detail(repository: NoteRepository, id: String = "0") = ResourceDetailViewModel(
        noteResource(repository),
        id,
        StandardTestDispatcher(testScheduler),
    ).also {
        it.onIntent(CrudDetailIntent.Load)
        advanceUntilIdle()
    }

    @Test
    fun `pages are appended and asking twice loads once`() = runTest {
        val repository = NoteRepository(count = 45)
        val viewModel = list(repository)
        assertEquals(20, viewModel.currentState.items.size)

        viewModel.onIntent(CrudListIntent.LoadNextPage)
        advanceUntilIdle()
        viewModel.onIntent(CrudListIntent.LoadNextPage)
        testScheduler.runCurrent()
        viewModel.onIntent(CrudListIntent.LoadNextPage)
        advanceUntilIdle()

        assertEquals(45, viewModel.currentState.items.size)
        assertFalse(viewModel.currentState.hasNext)
        assertEquals(listOf("list 1 {}", "list 2 {}", "list 3 {}"), repository.calls)
    }

    @Test
    fun `refresh asks past the cache`() = runTest {
        val repository = NoteRepository(count = 1)
        val viewModel = list(repository)

        repository.notes += Note("9", "new on the server")
        viewModel.onIntent(CrudListIntent.Refresh)
        advanceUntilIdle()

        assertEquals("fresh list 1 {}", repository.calls.last())
        assertEquals(2, viewModel.currentState.items.size)
        assertFalse(viewModel.currentState.isRefreshing)
    }

    @Test
    fun `a failed load can be tried again`() = runTest {
        val repository = NoteRepository(count = 2).apply { error = NetworkError.ConnectivityError() }
        val viewModel = list(repository)
        assertNotNull(viewModel.currentState.error)

        repository.error = null
        viewModel.onIntent(CrudListIntent.Load)
        advanceUntilIdle()

        assertNull(viewModel.currentState.error)
        assertEquals(2, viewModel.currentState.items.size)
    }

    @Test
    fun `search waits for the typing to stop and filters every page`() = runTest {
        val repository = NoteRepository(count = 45)
        val viewModel = list(repository)

        viewModel.search("note")
        viewModel.search("note 1")
        assertFalse(viewModel.currentState.hasNext)
        advanceTimeBy(100)
        assertEquals(1, repository.calls.size)
        advanceUntilIdle()

        assertEquals("list 1 {title[contain]=note 1}", repository.calls.last())
        assertEquals(11, viewModel.currentState.items.size)
    }

    @Test
    fun `a resource without a search filter ignores search`() = runTest {
        val repository = NoteRepository(count = 3)
        val viewModel = list(repository, searchable = false)

        viewModel.search("note 1")
        advanceUntilIdle()

        assertEquals(1, repository.calls.size)
    }

    @Test
    fun `an answer to an older request does not replace a newer one`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repository = NoteRepository(count = 3).apply { this.gate = gate }
        val viewModel = list(repository)

        viewModel.search("note 2")
        advanceUntilIdle()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("note 2"), viewModel.currentState.items.map { it.title })
        assertFalse(viewModel.currentState.isLoading)
    }

    @Test
    fun `delete needs a confirmation and runs once`() = runTest {
        val repository = NoteRepository(count = 1)
        val viewModel = detail(repository)

        viewModel.onIntent(CrudDetailIntent.ConfirmDelete)
        advanceUntilIdle()
        assertFalse("delete 0" in repository.calls)

        viewModel.onIntent(CrudDetailIntent.AskDelete)
        viewModel.onIntent(CrudDetailIntent.ConfirmDelete)
        viewModel.onIntent(CrudDetailIntent.ConfirmDelete)
        advanceUntilIdle()

        assertTrue(viewModel.currentState.isDeleted)
        assertEquals(1, repository.calls.count { it == "delete 0" })
    }

    @Test
    fun `a failed delete keeps the record and says why`() = runTest {
        val repository = NoteRepository(count = 1)
        val viewModel = detail(repository)

        repository.error = NetworkError.Forbidden()
        viewModel.onIntent(CrudDetailIntent.AskDelete)
        viewModel.onIntent(CrudDetailIntent.ConfirmDelete)
        advanceUntilIdle()

        assertFalse(viewModel.currentState.isDeleted)
        assertNotNull(viewModel.currentState.deleteError)
        assertNotNull(viewModel.currentState.item)
    }
}
