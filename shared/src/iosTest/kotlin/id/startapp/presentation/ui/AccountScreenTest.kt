package id.startapp.presentation.ui

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.presentation.screens.account.AccountOpener
import id.startapp.presentation.screens.account.AccountScreen
import id.startapp.presentation.screens.account.accountComponent
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.shell.AccountContent
import id.startapp.presentation.shell.AppShell
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AccountScreenTest {

    private val repository = FakeAuthRepository()

    private fun account(content: AccountContent) = accountComponent(AppShell(account = content), repository)

    @Test
    fun `by default sign out everywhere and sync are offered and sign out asks first`() = runComposeUiTest {
        val component = account(AccountContent())
        setContent { AccountScreen(component, isOnline = true) }

        onNodeWithText("Sign out everywhere").assertExists()
        onNodeWithText("Sync now").assertExists()
        onNodeWithText("Sign out").performScrollTo().performClick()

        onNodeWithText("Sign out?").assertExists()
        assertEquals(0, repository.logoutCallCount)
        onNodeWithText("Cancel").performClick()
        onNodeWithText("Sign out?").assertDoesNotExist()
    }

    @Test
    fun `a product can leave out sign out everywhere and sync`() = runComposeUiTest {
        val component = account(AccountContent(showSignOutEverywhere = false, showSync = false))
        setContent { AccountScreen(component, isOnline = true) }

        onAllNodesWithText("Sign out everywhere").assertCountEquals(0)
        onAllNodesWithText("Sync now").assertCountEquals(0)
    }

    @Test
    fun `a product's content is shown and its sign out asks first`() = runComposeUiTest {
        val own = AccountOpener { _, actions ->
            object : ScreenContent {
                @Composable
                override fun Content() {
                    Button(onClick = actions::signOut) { Text("Leave") }
                }
            }
        }
        val component = account(AccountContent(screen = own))
        setContent { AccountScreen(component, isOnline = true) }

        onNodeWithText("Leave").performClick()

        onNodeWithText("Sign out?").assertExists()
    }
}
