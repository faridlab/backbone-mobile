package id.startapp.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.decompose.ExperimentalDecomposeApi
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.PredictiveBackGestureOverlay
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.resume
import id.startapp.application.usecases.auth.CompleteMfaLoginUseCase
import id.startapp.application.usecases.auth.EnrolAtSignInUseCase
import id.startapp.application.usecases.auth.FakeAuthRepository
import id.startapp.application.usecases.auth.GetCurrentUserUseCase
import id.startapp.application.usecases.auth.LoginUseCase
import id.startapp.application.usecases.auth.LogoutUseCase
import id.startapp.presentation.root.Session
import id.startapp.presentation.screens.account.AccountViewModel
import id.startapp.presentation.screens.account.accountDependencies
import id.startapp.presentation.screens.auth.AuthDependencies
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.home.ScreenContent
import id.startapp.presentation.screens.home.ScreenOpener
import id.startapp.presentation.screens.login.LoginViewModel
import id.startapp.presentation.screens.main.MainComponent
import id.startapp.presentation.screens.main.MainDependencies
import id.startapp.presentation.screens.main.MainScreen
import id.startapp.presentation.screens.main.MainViewModel
import id.startapp.presentation.shell.AppTab
import id.startapp.presentation.shell.AuthOptions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf

/** Touches on the tabs and on the full screens above them, as a guest has them. */
@OptIn(ExperimentalTestApi::class, ExperimentalDecomposeApi::class)
class ShellTouchTest {

    private val back = BackDispatcher()
    private var presses = 0

    /** A screen with one button, which opens a full screen. */
    private val page = ScreenOpener { _, id, _, _, navigator ->
        object : ScreenContent {
            @Composable
            override fun Content() {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Button(
                        onClick = {
                            presses++
                            navigator.cover("detail", "a")
                        },
                    ) { Text("Open from $id") }
                }
            }
        }
    }

    private val detail = ScreenOpener { _, _, _, _, _ ->
        object : ScreenContent {
            @Composable
            override fun Content() {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) { Text("Full screen") }
            }
        }
    }

    private fun main(): MainComponent {
        val repository = FakeAuthRepository()
        val tabs = listOf(AppTab("saved", "Saved", Icons.Default.Home, page, badge = flowOf(3)))
        val lifecycle = LifecycleRegistry()
        val auth = AuthDependencies(
            AuthOptions(),
            loginViewModel = { message ->
                LoginViewModel(
                    LoginUseCase(repository),
                    CompleteMfaLoginUseCase(repository),
                    EnrolAtSignInUseCase(repository),
                    message,
                    Dispatchers.Unconfined,
                )
            },
            formViewModel = { _, _, _ -> error("No test here opens a form") },
        )
        val component = MainComponent(
            componentContext = DefaultComponentContext(lifecycle, backHandler = back),
            dependencies = MainDependencies(
                home = HomeResources(),
                homeScreen = page,
                tabs = tabs,
                covers = mapOf("detail" to detail),
                auth = auth,
                viewModel = {
                    MainViewModel(
                        emptyList(),
                        tabs,
                        GetCurrentUserUseCase(repository),
                        Dispatchers.Unconfined,
                        loadsAtStart = false,
                    )
                },
                accountViewModel = {
                    AccountViewModel(LogoutUseCase(repository), { 0 }, Dispatchers.Unconfined)
                },
                account = accountDependencies(),
            ),
            isOnline = flowOf(true),
            onSignedOut = {},
            context = Dispatchers.Unconfined,
            sessionLink = MainComponent.SessionLink(Session(signedIn = false)),
        )
        lifecycle.resume()
        return component
    }

    private fun ComposeUiTest.show(component: MainComponent, width: Dp = 400.dp) {
        setContent {
            PredictiveBackGestureOverlay(backDispatcher = back, backIcon = null, endEdgeEnabled = false) {
                Box(Modifier.size(width, 700.dp)) { MainScreen(component) }
            }
        }
    }

    private fun ComposeUiTest.tab(label: String) = onNode(hasText(label) and isSelectable())

    private val MainComponent.tab get() = stack.value.active.configuration
    private val MainComponent.cover get() = covers.value.active.configuration

    @Test
    fun `touches reach the tabs and their screens while no full screen is open`() = runComposeUiTest {
        val main = main()
        show(main)

        tab("Saved").performClick()
        waitForIdle()
        assertEquals(MainComponent.Config.Product("saved"), main.tab)

        onNodeWithText("Open from saved").performClick()
        waitForIdle()
        assertEquals(1, presses)
        onNodeWithText("Full screen").assertIsDisplayed()
    }

    @Test
    fun `a full screen takes the touches and hides the tabs until back closes it`() = runComposeUiTest {
        val main = main()
        show(main)
        val savedTab = tab("Saved").fetchSemanticsNode().boundsInRoot.center

        onNodeWithText("Open from home").performClick()
        waitForIdle()
        tab("Saved").assertDoesNotExist()
        onRoot().performTouchInput { click(savedTab) }
        waitForIdle()
        assertEquals(MainComponent.Config.Home, main.tab)

        runOnIdle { back.back() }
        waitForIdle()
        onNodeWithText("Full screen").assertDoesNotExist()
        // Also after the screen has animated away, nothing is left over the tabs.
        tab("Saved").performClick()
        waitForIdle()
        assertEquals(MainComponent.Config.Product("saved"), main.tab)
    }

    @Test
    fun `a swipe from the leading edge closes the full screen`() = runComposeUiTest {
        val main = main()
        show(main)
        onNodeWithText("Open from home").performClick()
        waitForIdle()

        onRoot().performTouchInput {
            swipe(Offset(2f, centerY), Offset(width * 0.8f, centerY), durationMillis = 300)
        }
        waitForIdle()

        assertEquals(MainComponent.Cover.None, main.cover)
        tab("Saved").performClick()
        waitForIdle()
        assertEquals(MainComponent.Config.Product("saved"), main.tab)
    }

    @Test
    fun `a guest opens sign-in from Account and closes it again`() = runComposeUiTest {
        val main = main()
        show(main)

        tab("Account").performClick()
        onNodeWithText("You are not signed in").assertIsDisplayed()
        onNodeWithText("Sign in").performClick()
        waitForIdle()
        assertTrue(main.cover is MainComponent.Cover.SignIn)

        onNodeWithContentDescription("Close").performClick()
        waitForIdle()

        assertEquals(MainComponent.Cover.None, main.cover)
        assertEquals(MainComponent.Config.Account, main.tab)
    }

    @Test
    fun `a wide window has the tabs at the side`() = runComposeUiTest {
        show(main(), width = 700.dp)

        val home = tab("Home").fetchSemanticsNode().boundsInRoot
        val account = tab("Account").fetchSemanticsNode().boundsInRoot

        assertEquals(home.left, account.left)
        assertTrue(account.top > home.top, "home $home, account $account")
    }
}
