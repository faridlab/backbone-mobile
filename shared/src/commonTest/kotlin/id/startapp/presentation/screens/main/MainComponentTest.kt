package id.startapp.presentation.screens.main

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.runtime.Composable
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.instancekeeper.InstanceKeeperDispatcher
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.resume
import com.arkivanov.essenty.lifecycle.stop
import com.arkivanov.essenty.statekeeper.SerializableContainer
import com.arkivanov.essenty.statekeeper.StateKeeperDispatcher
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.application.usecases.auth.GetCurrentUserUseCase
import id.startapp.application.usecases.auth.LogoutUseCase
import id.startapp.domain.auth.entity.User
import id.startapp.domain.types.Result
import id.startapp.presentation.resource.Note
import id.startapp.presentation.resource.NoteForm
import id.startapp.presentation.resource.NoteRepository
import id.startapp.presentation.resource.Resource
import id.startapp.presentation.resource.ResourceComponent
import id.startapp.presentation.resource.noteResource
import id.startapp.presentation.screens.account.AccountViewModel
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.screens.home.ScreenOpener
import id.startapp.presentation.screens.inbox.FakeNotificationInbox
import id.startapp.presentation.screens.inbox.InboxViewModel
import id.startapp.presentation.screens.inbox.notifications
import id.startapp.presentation.screens.main.MainComponent.Child
import id.startapp.presentation.screens.main.MainComponent.Config
import id.startapp.presentation.shell.AppTab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.Json

private val NOTES = Config.Product("notes")

/** A tab, or a Home entry, made of the generic record screens. */
private class NoteContent(val component: ResourceComponent<Note, NoteForm>) : ScreenContent {
    @Composable
    override fun Content() = Unit
}

private val openNotes = ScreenOpener { componentContext, _, _, onClose ->
    @Suppress("UNCHECKED_CAST")
    val resource = noteResource(NoteRepository(count = 2)) as Resource<Note, NoteForm>
    NoteContent(ResourceComponent(componentContext, resource, { true }, onClose, Dispatchers.Unconfined))
}

class MainComponentTest {

    private val repository = FakeAuthRepository()
    private val problems = mutableListOf<String?>()

    /** What a platform keeps for a component, so that a test can rebuild it the way a platform does. */
    private inner class Host(
        saved: SerializableContainer? = null,
        hasNotes: Boolean = true,
        inbox: FakeNotificationInbox? = null,
    ) {
        val lifecycle = LifecycleRegistry()
        val state = StateKeeperDispatcher(saved)
        val back = BackDispatcher()
        val main: MainComponent

        init {
            val tab = AppTab("notes", "Notes", Icons.Default.Home, openNotes, permission = "note:read")
            val tabs = if (hasNotes) listOf(tab) else emptyList()
            main = MainComponent(
                componentContext = DefaultComponentContext(lifecycle, state, InstanceKeeperDispatcher(), back),
                dependencies = MainDependencies(
                    home = HomeResources(opener = openNotes),
                    tabs = tabs,
                    viewModel = {
                        MainViewModel(
                            emptyList(),
                            tabs,
                            GetCurrentUserUseCase(repository),
                            Dispatchers.Unconfined,
                        )
                    },
                    accountViewModel = {
                        AccountViewModel(LogoutUseCase(repository), { 0 }, Dispatchers.Unconfined)
                    },
                    inboxViewModel = inbox?.let { { InboxViewModel(it, Dispatchers.Unconfined) } },
                ),
                isOnline = flowOf(true),
                onSignedOut = { problems += it },
                context = Dispatchers.Unconfined,
            )
            lifecycle.resume()
        }

        // Through text, as a saved state is after the process was killed.
        fun savedState(): SerializableContainer = Json.decodeFromString(
            SerializableContainer.serializer(),
            Json.encodeToString(SerializableContainer.serializer(), state.save()),
        )

        val shown get() = main.stack.value.active.configuration
        val child get() = main.stack.value.active.instance

        /** The record screens of the tab that is showing. */
        val notes: ResourceComponent<Note, NoteForm>
            get() = (assertIs<Child.Product>(child).content as NoteContent).component

        val homeNotes: ResourceComponent<Note, NoteForm>?
            get() = (assertIs<Child.Home>(child).component.openResource.value.child?.instance as NoteContent?)
                ?.component
    }

    private val ResourceComponent<*, *>.depth get() = stack.value.items.size

    private fun grant(permissions: List<String>) {
        repository.getCurrentUserResult = Result.Success(
            User(id = "1", username = "me", email = "me@example.com", permissions = permissions)
        )
    }

    @Test
    fun `each tab keeps its open record while another shows`() {
        grant(listOf("*"))
        val host = Host()
        assertEquals(Config.Home, host.shown)

        host.main.select(NOTES)
        val tab = host.notes
        tab.openDetail("1")
        host.main.select(Config.Account)
        host.main.select(Config.Home)
        host.main.select(NOTES)

        assertSame(tab, host.notes)
        assertEquals(2, tab.depth)
    }

    @Test
    fun `back closes what is open before returning to Home and leaving the app`() {
        grant(listOf("*"))
        val host = Host()
        assertFalse(host.back.back())

        host.main.select(NOTES)
        host.notes.openDetail("1")

        assertTrue(host.back.back())
        assertEquals(NOTES, host.shown)
        assertEquals(1, host.notes.depth)
        assertTrue(host.back.back())
        assertEquals(Config.Home, host.shown)
        assertFalse(host.back.back())
    }

    @Test
    fun `a record open on Home is closed first and left alone by another tab's back`() {
        grant(listOf("*"))
        val host = Host()
        assertIs<Child.Home>(host.child).component.open("notes")
        host.homeNotes!!.openDetail("1")

        host.main.select(Config.Account)
        assertTrue(host.back.back())
        assertEquals(Config.Home, host.shown)
        assertEquals(2, host.homeNotes!!.depth)

        assertTrue(host.back.back())
        assertEquals(1, host.homeNotes!!.depth)
        assertTrue(host.back.back())
        assertEquals(null, host.homeNotes)
        assertFalse(host.back.back())
    }

    @Test
    fun `the shown tab and every tab's open record survive the process being killed`() {
        grant(listOf("*"))
        val before = Host()
        assertIs<Child.Home>(before.child).component.open("notes")
        before.homeNotes!!.openDetail("0")
        before.main.select(NOTES)
        before.notes.openDetail("1")

        val after = Host(before.savedState())

        assertEquals(NOTES, after.shown)
        assertEquals(2, after.notes.depth)
        after.main.select(Config.Home)
        assertEquals(2, after.homeNotes!!.depth)
    }

    @Test
    fun `a restored tab the user may no longer see gives way to Home`() {
        grant(listOf("*"))
        val before = Host()
        before.main.select(NOTES)
        val saved = before.savedState()

        grant(emptyList())
        val after = Host(saved)

        assertEquals(Config.Home, after.shown)
    }

    @Test
    fun `a restored tab that an update removed gives way to Home`() {
        grant(listOf("*"))
        val before = Host()
        before.main.select(NOTES)

        val after = Host(before.savedState(), hasNotes = false)

        assertEquals(Config.Home, after.shown)
    }

    @Test
    fun `without the inbox there is no inbox tab`() {
        grant(listOf("*"))

        assertNull(Host().main.inbox)
    }

    @Test
    fun `the badge is read at start and on each return to the app`() {
        grant(listOf("*"))
        val server = FakeNotificationInbox(notifications(2))
        val host = Host(inbox = server)
        assertEquals(listOf("count"), server.calls)
        assertEquals(2L, host.main.inbox?.currentState?.unreadCount)

        host.lifecycle.stop()
        server.rows = notifications(5)
        host.lifecycle.resume()

        assertEquals(listOf("count", "count"), server.calls)
        assertEquals(5L, host.main.inbox?.currentState?.unreadCount)
    }

    @Test
    fun `selecting the inbox reads the list and so does returning to it`() {
        grant(listOf("*"))
        val server = FakeNotificationInbox(notifications(2))
        val host = Host(inbox = server)
        server.calls.clear()

        host.main.select(Config.Inbox)
        assertIs<Child.Inbox>(host.child)
        assertTrue("list 1" in server.calls)

        server.calls.clear()
        host.lifecycle.stop()
        host.lifecycle.resume()
        assertTrue("list 1" in server.calls)
    }

    @Test
    fun `a restored inbox that an update switched off gives way to Home`() {
        grant(listOf("*"))
        val before = Host(inbox = FakeNotificationInbox())
        before.main.select(Config.Inbox)

        val after = Host(before.savedState())

        assertEquals(Config.Home, after.shown)
    }
}
