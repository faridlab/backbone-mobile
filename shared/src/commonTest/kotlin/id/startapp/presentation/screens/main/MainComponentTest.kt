package id.startapp.presentation.screens.main

import id.startapp.presentation.screens.account.TwoFactorViewModel
import id.startapp.presentation.screens.account.TwoFactorIntent
import id.startapp.presentation.screens.account.FakeTwoFactorSettings
import id.startapp.presentation.screens.account.ChangePasswordIntent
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
import id.startapp.domain.auth.entity.UserRole
import id.startapp.infrastructure.repository.FakeKeyValueStorage
import id.startapp.presentation.appearance.Appearance
import id.startapp.presentation.appearance.ThemeMode
import id.startapp.presentation.navigation.TabIds
import id.startapp.presentation.screens.account.AccountComponent
import id.startapp.presentation.screens.account.AccountViewModel
import id.startapp.presentation.screens.account.accountDependencies
import id.startapp.presentation.shell.AccountContent
import id.startapp.presentation.shell.AppShell
import id.startapp.presentation.shell.ProfileRow
import id.startapp.presentation.shell.SettingsItem
import id.startapp.presentation.shell.SettingsSection
import id.startapp.presentation.words.Language
import id.startapp.presentation.words.Words
import kotlinx.coroutines.test.runTest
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.Json

private val NOTES = Config.Product("notes")

/** A tab, or a Home entry, made of the generic record screens. */
private class NoteContent(val component: ResourceComponent<Note, NoteForm>) : ScreenContent {
    @Composable
    override fun Content() = Unit
}

private val openNotes = ScreenOpener { componentContext, _, _, onClose, _ ->
    @Suppress("UNCHECKED_CAST")
    val resource = noteResource(NoteRepository(count = 2)) as Resource<Note, NoteForm>
    NoteContent(ResourceComponent(componentContext, resource, { true }, onClose, Dispatchers.Unconfined))
}

class MainComponentTest {

    private val repository = FakeAuthRepository()
    private val problems = mutableListOf<String?>()
    private val storage = FakeKeyValueStorage()

    private val item = SettingsItem("help", "Help", openNotes, permission = "help:read")
    private val shell = AppShell(
        account = AccountContent(
            profileRows = { user -> listOf(ProfileRow("Role", user.role.name)) },
            settings = listOf(SettingsSection("Support", listOf(item))),
        ),
    )

    /** What a platform keeps for a component, so that a test can rebuild it the way a platform does. */
    private inner class Host(
        saved: SerializableContainer? = null,
        hasNotes: Boolean = true,
        inbox: FakeNotificationInbox? = null,
        shell: AppShell = this@MainComponentTest.shell,
        twoFactor: FakeTwoFactorSettings? = null,
        badge: Flow<Int>? = null,
        homeScreen: ScreenOpener? = null,
        covers: Map<String, ScreenOpener> = mapOf("notes" to openNotes),
        secondTab: Boolean = false,
    ) {
        val lifecycle = LifecycleRegistry()
        val state = StateKeeperDispatcher(saved)
        val back = BackDispatcher()
        val main: MainComponent

        init {
            val tab = AppTab("notes", "Notes", Icons.Default.Home, openNotes, "note:read", badge)
            val other = AppTab("other", "Other", Icons.Default.Home, openNotes)
            val tabs = if (hasNotes) listOfNotNull(tab, other.takeIf { secondTab }) else emptyList()
            main = MainComponent(
                componentContext = DefaultComponentContext(lifecycle, state, InstanceKeeperDispatcher(), back),
                dependencies = MainDependencies(
                    home = HomeResources(opener = openNotes),
                    homeScreen = homeScreen,
                    covers = covers,
                    tabs = tabs,
                    viewModel = {
                        MainViewModel(
                            emptyList(),
                            tabs,
                            GetCurrentUserUseCase(repository),
                            Dispatchers.Unconfined,
                            allSettings = shell.account.settings,
                        )
                    },
                    accountViewModel = {
                        AccountViewModel(LogoutUseCase(repository), { 0 }, Dispatchers.Unconfined)
                    },
                    inboxViewModel = inbox?.let { { InboxViewModel(it, Dispatchers.Unconfined) } },
                    account = accountDependencies(
                        shell = shell,
                        words = Words(storage),
                        appearance = Appearance(storage),
                        twoFactorViewModel = twoFactor?.let { { TwoFactorViewModel(it, Dispatchers.Unconfined) } },
                    ),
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

        val account: AccountComponent
            get() {
                main.select(Config.Account)
                return assertIs<Child.Account>(child).component
            }

        val shown get() = main.stack.value.active.configuration
        val child get() = main.stack.value.active.instance

        /** The record screens of the tab that is showing. */
        val notes: ResourceComponent<Note, NoteForm>
            get() = (assertIs<Child.Product>(child).content as NoteContent).component

        val cover get() = main.covers.value.active.configuration

        /** The record screens of the full screen on top. */
        val coverNotes: ResourceComponent<Note, NoteForm>
            get() = (assertIs<MainComponent.CoverChild.Screen>(main.covers.value.active.instance).content as NoteContent)
                .component

        val homeNotes: ResourceComponent<Note, NoteForm>?
            get() = (assertIs<Child.Home>(child).component.openResource.value.child?.instance as NoteContent?)
                ?.component
    }

    @Test
    fun `two-factor is hidden unless the product says where the service has it`() {
        val account = Host().account

        assertFalse(account.offersTwoFactor)
        account.openTwoFactor()
        assertIs<AccountComponent.Child.Overview>(account.stack.value.active.instance)
    }

    @Test
    fun `a restored two-factor screen that is no longer offered is closed`() {
        val before = Host(twoFactor = FakeTwoFactorSettings())
        before.account.openTwoFactor()

        val restored = Host(before.savedState())

        assertIs<AccountComponent.Child.Overview>(restored.account.stack.value.active.instance)
    }

    @Test
    fun `the saved state holds no password and no secret or code`() {
        val host = Host(twoFactor = FakeTwoFactorSettings())
        val account = host.account
        account.openChangePassword()
        assertIs<AccountComponent.Child.ChangePassword>(account.stack.value.active.instance)
            .viewModel.onIntent(ChangePasswordIntent.CurrentChanged("typedSecret1"))
        account.close()
        account.openTwoFactor()
        val twoFactor = assertIs<AccountComponent.Child.TwoFactor>(account.stack.value.active.instance).viewModel
        twoFactor.onIntent(TwoFactorIntent.TurnOn)
        twoFactor.onIntent(TwoFactorIntent.CodeChanged("987654"))

        val saved = Json.encodeToString(SerializableContainer.serializer(), host.state.save())
        val restored = Host(host.savedState(), twoFactor = FakeTwoFactorSettings())

        val screens = restored.account.stack.value.items
        val configs = screens.joinToString { it.configuration.toString() } + saved
        assertIs<AccountComponent.Child.TwoFactor>(screens.last().instance)
        val secrets = listOf("typedSecret1", "987654", FakeTwoFactorSettings.SETUP.secret)
        assertTrue(secrets.none { it in configs }, configs)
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
    fun `a tab's badge follows what the product counts`() {
        grant(listOf("*"))
        val count = MutableStateFlow(2)
        val host = Host(badge = count)
        assertEquals(mapOf("notes" to 2), host.main.badges.value)

        count.value = 0

        assertEquals(mapOf("notes" to 0), host.main.badges.value)
    }

    @Test
    fun `the product's own screens replace the list on the Home tab`() {
        grant(listOf("*"))
        val host = Host(homeScreen = openNotes)

        assertIs<Child.ProductHome>(host.child)
        host.main.select(Config.Account)
        assertTrue(host.back.back())
        assertIs<Child.ProductHome>(host.child)
    }

    @Test
    fun `two product tabs each keep their open record`() {
        grant(listOf("*"))
        val host = Host(secondTab = true)
        host.main.select(NOTES)
        host.notes.openDetail("1")

        host.main.select(Config.Product("other"))
        host.main.select(NOTES)

        assertEquals(2, host.notes.depth)
    }

    @Test
    fun `back closes the top full screen before what is open in the tab`() {
        grant(listOf("*"))
        val host = Host()
        host.main.select(NOTES)
        host.notes.openDetail("1")
        host.main.cover("notes", "a")
        host.main.cover("notes", "b")
        host.coverNotes.openDetail("0")

        // The screen's own record, the screen, the one below it, the tab's record, then Home.
        assertTrue(host.back.back())
        assertEquals(MainComponent.Cover.Screen("notes", "b"), host.cover)
        assertEquals(1, host.coverNotes.depth)
        assertTrue(host.back.back())
        assertEquals(MainComponent.Cover.Screen("notes", "a"), host.cover)
        assertTrue(host.back.back())
        assertEquals(MainComponent.Cover.None, host.cover)
        assertEquals(2, host.notes.depth)
        assertTrue(host.back.back())
        assertEquals(1, host.notes.depth)
        assertTrue(host.back.back())
        assertEquals(Config.Home, host.shown)
        assertFalse(host.back.back())
    }

    @Test
    fun `a full screen opened again comes to the top instead of opening twice`() {
        grant(listOf("*"))
        val host = Host()
        host.main.cover("notes", "a")
        host.main.cover("notes", "b")

        host.main.cover("notes", "a")

        assertEquals(listOf("b", "a"), host.main.covers.value.items.drop(1).map {
            (it.configuration as MainComponent.Cover.Screen).id
        })
        host.main.closeCover()
        host.main.closeCover()
        host.main.closeCover()
        assertEquals(MainComponent.Cover.None, host.cover)
    }

    @Test
    fun `selecting a tab closes the full screens`() {
        grant(listOf("*"))
        val host = Host()
        host.main.cover("notes", "a")

        host.main.selectTab(TabIds.ACCOUNT)

        assertEquals(MainComponent.Cover.None, host.cover)
        assertEquals(Config.Account, host.shown)
        host.main.selectTab("notes")
        assertEquals(NOTES, host.shown)
    }

    @Test
    fun `selecting a tab the user may not see does nothing`() {
        grant(emptyList())
        val host = Host()

        host.main.selectTab("notes")

        assertEquals(Config.Home, host.shown)
    }

    @Test
    fun `the full screens survive the process being killed and an update can remove one`() {
        grant(listOf("*"))
        val before = Host()
        before.main.cover("notes", "a")
        before.coverNotes.openDetail("1")
        val saved = before.savedState()

        val after = Host(saved)
        assertEquals(MainComponent.Cover.Screen("notes", "a"), after.cover)
        assertEquals(2, after.coverNotes.depth)

        assertEquals(MainComponent.Cover.None, Host(saved, covers = emptyMap()).cover)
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

    private val AccountComponent.shownConfig get() = stack.value.active.configuration

    @Test
    fun `a settings screen stays open over another tab and back returns to the list`() {
        grant(listOf("*"))
        val host = Host()
        host.account.open("help")
        val opened = assertIs<AccountComponent.Child.Section>(host.account.stack.value.active.instance)

        host.main.select(Config.Home)
        assertSame(opened, host.account.stack.value.active.instance)

        assertTrue(host.back.back())
        assertEquals(AccountComponent.Config.Overview, host.account.shownConfig)
        assertEquals(Config.Account, host.shown)
        assertTrue(host.back.back())
        assertEquals(Config.Home, host.shown)
    }

    @Test
    fun `an open settings screen survives the process being killed`() {
        grant(listOf("*"))
        val before = Host()
        before.account.open("help")

        val after = Host(before.savedState())

        assertEquals(Config.Account, after.shown)
        assertEquals(AccountComponent.Config.Section("help"), after.account.shownConfig)
    }

    @Test
    fun `a restored settings screen that was removed or is no longer permitted closes`() {
        grant(listOf("*"))
        val before = Host()
        before.account.open("help")
        val saved = before.savedState()

        assertEquals(AccountComponent.Config.Overview, Host(saved, shell = AppShell()).account.shownConfig)
        grant(emptyList())
        assertEquals(AccountComponent.Config.Overview, Host(saved).account.shownConfig)
    }

    @Test
    fun `the profile shows the rows the product makes from the user`() {
        grant(listOf("*"))
        val host = Host()
        val user = User(id = "1", username = "me", email = "me@example.com", role = UserRole.ADMIN)

        assertEquals(listOf(ProfileRow("Role", "ADMIN")), host.account.profileRows(user))
    }

    @Test
    fun `appearance and language chosen on the tab are saved`() = runTest {
        grant(listOf("*"))
        val account = Host().account

        account.chooseAppearance(ThemeMode.Dark)
        account.chooseLanguage(Language.Indonesian)

        assertEquals(ThemeMode.Dark, Appearance(storage).apply { load() }.choice.value)
        assertEquals(Language.Indonesian, Words(storage).apply { load() }.choice.value)
    }
}
