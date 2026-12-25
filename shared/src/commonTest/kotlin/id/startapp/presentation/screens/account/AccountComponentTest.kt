package id.startapp.presentation.screens.account

import androidx.compose.runtime.Composable
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.screens.home.ScreenOpener
import id.startapp.presentation.shell.AccountContent
import id.startapp.presentation.shell.AppShell
import id.startapp.presentation.shell.SettingsItem
import id.startapp.presentation.shell.SettingsSection
import id.startapp.presentation.words.Language
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val BLANK = object : ScreenContent {
    @Composable
    override fun Content() = Unit
}

class AccountComponentTest {

    private val repository = FakeAuthRepository()
    private var actions: AccountActions? = null

    private val screen = ScreenOpener { _, _, _, _, _ -> BLANK }

    private fun component(content: AccountOpener?): AccountComponent {
        val items = listOf(SettingsItem("help", "Help", screen))
        val shell = AppShell(
            account = AccountContent(settings = listOf(SettingsSection("Mine", items)), screen = content),
        )
        return accountComponent(shell, repository)
    }

    private fun own() = component { _, account ->
        actions = account
        BLANK
    }

    private val AccountComponent.child get() = stack.value.active.instance

    @Test
    fun `without content of its own the product gets the overview`() {
        assertEquals(AccountComponent.Child.Overview, component(content = null).child)
    }

    @Test
    fun `the product's content is given the user and signs out through the same question`() {
        val component = own()

        assertIs<AccountComponent.Child.Custom>(component.child)
        val account = actions!!
        assertEquals("me@example.com", account.user.value?.email)

        account.signOut()
        assertTrue(account.signOutState.value.isConfirmingSignOut)
        assertEquals(0, repository.logoutCallCount)

        component.viewModel.onIntent(AccountIntent.ConfirmSignOut)
        assertTrue(account.signOutState.value.isSignedOut)
    }

    @Test
    fun `what the content opens goes on top and closes back to it`() {
        val component = own()
        val account = actions!!

        account.openChangePassword()
        assertIs<AccountComponent.Child.ChangePassword>(component.child)
        component.close()
        assertIs<AccountComponent.Child.Custom>(component.child)

        account.open("help")
        assertIs<AccountComponent.Child.Section>(component.child)
        component.close()

        account.open("not-declared")
        assertIs<AccountComponent.Child.Custom>(component.child)
    }

    @Test
    fun `the language chosen from the content is the app's`() {
        own()
        val account = actions!!
        assertNull(account.language.value)

        account.chooseLanguage(Language.entries.first())

        assertEquals(Language.entries.first(), account.language.value)
    }
}
