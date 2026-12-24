package id.startapp.presentation.resource

import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.instancekeeper.InstanceKeeperDispatcher
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.destroy
import com.arkivanov.essenty.lifecycle.resume
import com.arkivanov.essenty.statekeeper.SerializableContainer
import com.arkivanov.essenty.statekeeper.StateKeeperDispatcher
import id.startapp.core.viewmodel.CrudFormIntent
import id.startapp.domain.types.NetworkError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

private val EVERYTHING: (String) -> Boolean = { true }

@OptIn(ExperimentalCoroutinesApi::class)
class ResourceComponentTest {

    /** What a platform keeps for a component, so that a test can rebuild it the way a platform does. */
    private class Host(
        val instances: InstanceKeeperDispatcher = InstanceKeeperDispatcher(),
        saved: SerializableContainer? = null,
    ) {
        val lifecycle = LifecycleRegistry()
        val state = StateKeeperDispatcher(saved)
        val back = BackDispatcher()
        var closed = 0
        val context = DefaultComponentContext(lifecycle, state, instances, back)

        // Through text, as a saved state is after the process was killed.
        fun savedState(): SerializableContainer =
            Json.decodeFromString(SerializableContainer.serializer(), Json.encodeToString(
                SerializableContainer.serializer(), state.save(),
            ))
    }

    private fun TestScope.open(
        repository: NoteRepository,
        host: Host = Host(),
        can: (String) -> Boolean = EVERYTHING,
    ): Pair<Host, ResourceComponent<Note, NoteForm>> {
        val resource: Resource<*, *> = noteResource(repository)
        @Suppress("UNCHECKED_CAST")
        val component = ResourceComponent(
            host.context,
            resource as Resource<Note, NoteForm>,
            can,
            { host.closed++ },
            StandardTestDispatcher(testScheduler),
        )
        host.lifecycle.resume()
        advanceUntilIdle()
        return host to component
    }

    private val ResourceComponent<*, *>.active get() = stack.value.active.instance

    @Suppress("UNCHECKED_CAST")
    private val ResourceComponent<*, *>.form
        get() = assertIs<ResourceComponent.Child.Form<Note, NoteForm>>(active).viewModel

    @Suppress("UNCHECKED_CAST")
    private val ResourceComponent<*, *>.list
        get() = (stack.value.items.first().instance as ResourceComponent.Child.List<Note>).viewModel

    @Test
    fun `a saved new record closes the form and refreshes the list`() = runTest {
        val repository = NoteRepository()
        val (_, component) = open(repository)

        component.openCreate()
        component.form.onIntent(CrudFormIntent.Change("title", "new"))
        component.form.onIntent(CrudFormIntent.Submit)
        advanceUntilIdle()

        assertIs<ResourceComponent.Child.List<*>>(component.active)
        assertEquals(listOf("new"), component.list.currentState.items.map { it.title })
    }

    @Test
    fun `delete goes back to a list without the record`() = runTest {
        val repository = NoteRepository(count = 2)
        val (_, component) = open(repository)

        component.openDetail("0")
        advanceUntilIdle()
        val detail = assertIs<ResourceComponent.Child.Detail<*>>(component.active).viewModel
        detail.onIntent(CrudDetailIntent.AskDelete)
        detail.onIntent(CrudDetailIntent.ConfirmDelete)
        advanceUntilIdle()

        assertIs<ResourceComponent.Child.List<*>>(component.active)
        assertEquals(listOf("1"), component.list.currentState.items.map { it.id })
    }

    @Test
    fun `actions the user lacks cannot be opened`() = runTest {
        val (_, component) = open(NoteRepository(count = 1), can = { it == "note:read" })

        assertFalse(component.canCreate)
        assertFalse(component.canEdit)
        assertFalse(component.canDelete)
        component.openCreate()
        component.openEdit("0")

        assertIs<ResourceComponent.Child.List<*>>(component.active)
    }

    @Test
    fun `each action follows its own permission`() = runTest {
        val (_, component) = open(NoteRepository(), can = { it == "note:create" })

        assertTrue(component.canCreate)
        assertFalse(component.canEdit)
        assertFalse(component.canDelete)
    }

    @Test
    fun `system back walks the screens and then closes`() = runTest {
        val (host, component) = open(NoteRepository(count = 1))
        component.openDetail("0")
        component.openEdit("0")
        advanceUntilIdle()

        host.back.back()
        assertIs<ResourceComponent.Child.Detail<*>>(component.active)
        host.back.back()
        assertIs<ResourceComponent.Child.List<*>>(component.active)
        assertEquals(0, host.closed)
        host.back.back()

        assertEquals(1, host.closed)
    }

    @Test
    fun `leaving a form with unsaved input asks first`() = runTest {
        val (host, component) = open(NoteRepository())
        component.openCreate()
        component.form.onIntent(CrudFormIntent.Change("title", "typed"))

        host.back.back()
        assertTrue(component.form.currentState.isConfirmingDiscard)
        component.form.onIntent(CrudFormIntent.KeepEditing)
        component.back()
        assertTrue(component.form.currentState.isConfirmingDiscard)
        component.discard()

        assertIs<ResourceComponent.Child.List<*>>(component.active)
        assertEquals(0, host.closed)
    }

    @Test
    fun `back waits while a record is being saved or deleted`() = runTest {
        val repository = NoteRepository(count = 1)
        val (host, component) = open(repository)
        component.openDetail("0")
        advanceUntilIdle()
        val gate = CompletableDeferred<Unit>()
        repository.gate = gate

        val detail = assertIs<ResourceComponent.Child.Detail<*>>(component.active).viewModel
        detail.onIntent(CrudDetailIntent.AskDelete)
        detail.onIntent(CrudDetailIntent.ConfirmDelete)
        host.back.back()
        component.back()
        assertIs<ResourceComponent.Child.Detail<*>>(component.active)
        gate.complete(Unit)
        advanceUntilIdle()
        assertIs<ResourceComponent.Child.List<*>>(component.active)

        repository.gate = CompletableDeferred()
        component.openCreate()
        component.form.onIntent(CrudFormIntent.Change("title", "slow"))
        component.form.onIntent(CrudFormIntent.Submit)
        host.back.back()
        component.back()
        assertIs<ResourceComponent.Child.Form<*, *>>(component.active)
        assertFalse(component.form.currentState.isConfirmingDiscard)
    }

    @Test
    fun `a create sent again after the process was killed keeps its key`() = runTest {
        val repository = NoteRepository().apply { error = NetworkError.ConnectivityError() }
        val (host, component) = open(repository)
        component.openCreate()
        advanceUntilIdle()
        component.form.onIntent(CrudFormIntent.Change("title", "typed"))
        component.form.onIntent(CrudFormIntent.Submit)
        advanceUntilIdle()

        val saved = host.savedState()
        host.lifecycle.destroy()
        val (_, rebuilt) = open(repository, Host(saved = saved))
        rebuilt.form.onIntent(CrudFormIntent.Submit)
        advanceUntilIdle()

        assertEquals(2, repository.createKeys.size)
        assertEquals(repository.createKeys[0], repository.createKeys[1])
    }

    @Test
    fun `restored input is asked about even while its record cannot be loaded`() = runTest {
        val repository = NoteRepository(count = 1)
        val (host, component) = open(repository)
        component.openEdit("0")
        advanceUntilIdle()
        component.form.onIntent(CrudFormIntent.Change("title", "typed"))

        val saved = host.savedState()
        host.lifecycle.destroy()
        repository.error = NetworkError.ConnectivityError()
        val (again, rebuilt) = open(repository, Host(saved = saved))
        again.back.back()

        assertTrue(rebuilt.form.currentState.isConfirmingDiscard)
    }

    @Test
    fun `an untouched form closes at once`() = runTest {
        val (host, component) = open(NoteRepository())
        component.openCreate()
        advanceUntilIdle()

        host.back.back()

        assertIs<ResourceComponent.Child.List<*>>(component.active)
    }

    @Test
    fun `rotation keeps the form and a save that finishes meanwhile still closes it`() = runTest {
        val repository = NoteRepository()
        val (host, component) = open(repository)
        component.openCreate()
        val viewModel = component.form
        viewModel.onIntent(CrudFormIntent.Change("title", "typed"))

        val saved = host.savedState()
        host.lifecycle.destroy()
        viewModel.onIntent(CrudFormIntent.Submit)
        advanceUntilIdle()
        val (_, rebuilt) = open(repository, Host(host.instances, saved))

        assertIs<ResourceComponent.Child.List<*>>(rebuilt.active)
        assertEquals(1, repository.notes.size)
    }

    @Test
    fun `rotation keeps the same view model`() = runTest {
        val repository = NoteRepository()
        val (host, component) = open(repository)
        component.openCreate()
        val viewModel = component.form

        val saved = host.savedState()
        host.lifecycle.destroy()
        val (_, rebuilt) = open(repository, Host(host.instances, saved))

        assertSame(viewModel, rebuilt.form)
    }

    @Test
    fun `unsaved input comes back after the process is killed`() = runTest {
        val repository = NoteRepository(count = 1)
        val (host, component) = open(repository)
        component.openDetail("0")
        component.openEdit("0")
        advanceUntilIdle()
        val viewModel = component.form
        viewModel.onIntent(CrudFormIntent.Change("title", "typed"))

        val saved = host.savedState()
        host.lifecycle.destroy()
        val (_, rebuilt) = open(repository, Host(saved = saved))

        assertNotSame(viewModel, rebuilt.form)
        assertEquals("typed", rebuilt.form.currentState.values["title"])
        assertTrue(rebuilt.form.currentState.isDirty)
        rebuilt.discard()
        assertIs<ResourceComponent.Child.Detail<*>>(rebuilt.active)
    }
}
