package id.startapp.presentation.resource

import id.startapp.core.usecase.toUseCases
import id.startapp.core.viewmodel.BaseCrudFormViewModel
import id.startapp.core.viewmodel.CrudFormIntent
import id.startapp.domain.types.NetworkError
import id.startapp.presentation.words.Phrase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BaseCrudFormViewModelTest {

    private fun TestScope.form(
        repository: NoteRepository,
        id: String? = null,
        restored: Map<String, String> = emptyMap(),
    ) = BaseCrudFormViewModel(
        NoteService(repository.toUseCases()),
        noteForm,
        id,
        restored,
        context = StandardTestDispatcher(testScheduler),
    ).also { advanceUntilIdle() }

    private fun BaseCrudFormViewModel<*, *>.type(key: String, value: String) =
        onIntent(CrudFormIntent.Change(key, value))

    private fun TestScope.submit(viewModel: BaseCrudFormViewModel<*, *>) {
        viewModel.onIntent(CrudFormIntent.Submit)
        advanceUntilIdle()
    }

    @Test
    fun `create sends the typed values`() = runTest {
        val repository = NoteRepository()
        val viewModel = form(repository)

        viewModel.type("title", "first")
        viewModel.type("item_count", "3")
        submit(viewModel)

        assertEquals("first", repository.notes.single().title)
        assertEquals(3, repository.notes.single().count)
        assertTrue(viewModel.currentState.isSaved)
        assertFalse(viewModel.currentState.isDirty)
    }

    @Test
    fun `edit starts from the fresh record and keeps what the form does not show`() = runTest {
        val repository = NoteRepository(count = 1)
        val viewModel = form(repository, id = "0")
        assertEquals("fresh get 0", repository.calls.single())
        assertEquals("note 0", viewModel.currentState.values["title"])

        viewModel.type("title", "renamed")
        submit(viewModel)

        assertEquals(Note("0", "renamed", null, "kept"), repository.notes.single())
    }

    @Test
    fun `a required field and unreadable input are refused before the server`() = runTest {
        val repository = NoteRepository()
        val viewModel = form(repository)

        viewModel.type("item_count", "many")
        submit(viewModel)

        assertEquals(setOf("title", "item_count"), viewModel.currentState.fieldErrors.keys)
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `validator errors land on their field`() = runTest {
        val viewModel = form(NoteRepository())

        viewModel.type("title", "bad")
        submit(viewModel)

        assertEquals("Title is bad", viewModel.currentState.fieldErrors["title"])
        assertNull(viewModel.currentState.error)
    }

    @Test
    fun `server errors land on their field however it is spelled`() = runTest {
        val repository = NoteRepository().apply {
            error = NetworkError.ValidationError(
                mapOf("itemCount" to "too high", "general" to "Quota reached", "lines/0" to "empty"),
            )
        }
        val viewModel = form(repository)
        viewModel.type("title", "x")
        submit(viewModel)

        assertEquals(mapOf("item_count" to "too high"), viewModel.currentState.fieldErrors)
        assertEquals(Phrase("Quota reached\nlines/0: empty"), viewModel.currentState.error)
        assertFalse(viewModel.currentState.isSaving)

        viewModel.type("item_count", "1")
        assertTrue(viewModel.currentState.fieldErrors.isEmpty())
    }

    @Test
    fun `a failed save keeps the input and can be sent again`() = runTest {
        val repository = NoteRepository().apply { error = NetworkError.ConnectivityError() }
        val viewModel = form(repository)
        viewModel.type("title", "x")
        submit(viewModel)
        assertNotNull(viewModel.currentState.error)
        assertEquals("x", viewModel.currentState.values["title"])

        repository.error = null
        submit(viewModel)

        assertTrue(viewModel.currentState.isSaved)
    }

    @Test
    fun `saving again after a timeout sends the same key`() = runTest {
        val repository = NoteRepository().apply { error = NetworkError.ConnectivityError() }
        val viewModel = form(repository)
        viewModel.type("title", "x")
        submit(viewModel)
        submit(viewModel)

        assertNotNull(repository.createKeys[0])
        assertEquals(repository.createKeys[0], repository.createKeys[1])
    }

    @Test
    fun `changed input and another form are new creates with their own key`() = runTest {
        val repository = NoteRepository().apply { error = NetworkError.ConnectivityError() }
        val viewModel = form(repository)
        viewModel.type("title", "x")
        submit(viewModel)
        viewModel.type("title", "y")
        submit(viewModel)
        val other = form(repository)
        other.type("title", "y")
        submit(other)

        assertEquals(3, repository.createKeys.filterNotNull().toSet().size)
    }

    @Test
    fun `a second submit does nothing while the first runs or after it`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repository = NoteRepository().apply { this.gate = gate }
        val viewModel = form(repository)
        viewModel.type("title", "once")

        viewModel.onIntent(CrudFormIntent.Submit)
        viewModel.onIntent(CrudFormIntent.Submit)
        advanceUntilIdle()
        viewModel.type("title", "changed while saving")
        viewModel.onIntent(CrudFormIntent.Submit)
        gate.complete(Unit)
        advanceUntilIdle()
        submit(viewModel)

        assertEquals(listOf("create"), repository.calls)
        assertEquals("once", repository.notes.single().title)
    }

    @Test
    fun `only the changed input is stored and it is laid over the record as it is now`() = runTest {
        val repository = NoteRepository(count = 1)
        val before = form(repository, id = "0")
        before.type("item_count", "7")
        assertEquals(mapOf("item_count" to "7"), before.changes())

        repository.notes[0] = repository.notes[0].copy(title = "renamed elsewhere")
        val after = form(repository, id = "0", restored = before.changes())

        assertEquals("7", after.currentState.values["item_count"])
        assertEquals("renamed elsewhere", after.currentState.values["title"])
        assertTrue(after.currentState.isDirty)
    }

    @Test
    fun `restored input survives a record that cannot be loaded yet`() = runTest {
        val repository = NoteRepository(count = 1).apply { error = NetworkError.ConnectivityError() }
        val viewModel = form(repository, id = "0", restored = mapOf("title" to "typed"))
        assertNotNull(viewModel.currentState.loadError)
        assertEquals(mapOf("title" to "typed"), viewModel.changes())
        submit(viewModel)
        assertEquals(listOf("fresh get 0"), repository.calls)

        repository.error = null
        viewModel.onIntent(CrudFormIntent.Load)
        advanceUntilIdle()

        assertEquals("typed", viewModel.currentState.values["title"])
    }
}
