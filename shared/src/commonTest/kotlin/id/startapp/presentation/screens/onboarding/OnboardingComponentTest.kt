package id.startapp.presentation.screens.onboarding

import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.instancekeeper.InstanceKeeperDispatcher
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.resume
import com.arkivanov.essenty.statekeeper.SerializableContainer
import com.arkivanov.essenty.statekeeper.StateKeeperDispatcher
import id.startapp.presentation.shell.OnboardingPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

private val PAGES = listOf(OnboardingPage("One", "1"), OnboardingPage("Two", "2"), OnboardingPage("Three", "3"))

class OnboardingComponentTest {

    private class Host(pages: List<OnboardingPage> = PAGES, saved: SerializableContainer? = null) {
        private val lifecycle = LifecycleRegistry()
        private val state = StateKeeperDispatcher(saved)
        val back = BackDispatcher()
        val component = OnboardingComponent(
            componentContext = DefaultComponentContext(lifecycle, state, InstanceKeeperDispatcher(), back),
            pages = pages,
            finish = {},
        )

        init {
            lifecycle.resume()
        }

        // Through text, as a saved state is after the process was killed.
        fun savedState(): SerializableContainer = Json.decodeFromString(
            SerializableContainer.serializer(),
            Json.encodeToString(SerializableContainer.serializer(), state.save()),
        )

        val page get() = component.page.value
    }

    @Test
    fun `it starts on the first page where back is left to the app`() {
        val host = Host()

        assertEquals(0, host.page)
        assertFalse(host.back.back())
    }

    @Test
    fun `back goes to the previous page until the first`() {
        val host = Host()
        host.component.show(2)

        assertTrue(host.back.back())
        assertEquals(1, host.page)
        assertTrue(host.back.back())
        assertEquals(0, host.page)
        assertFalse(host.back.back())
    }

    @Test
    fun `there is no page before the first or after the last`() {
        val host = Host()

        host.component.show(7)
        assertEquals(2, host.page)
        host.component.show(-1)
        assertEquals(0, host.page)
    }

    @Test
    fun `the shown page survives the app being rebuilt`() {
        val before = Host()
        before.component.show(1)

        val after = Host(saved = before.savedState())

        assertEquals(1, after.page)
        assertTrue(after.back.back())
        assertEquals(0, after.page)
    }

    @Test
    fun `a restored page that an update removed gives way to the last one`() {
        val before = Host()
        before.component.show(2)
        val saved = before.savedState()

        assertEquals(0, Host(PAGES.take(1), saved).page)
        assertEquals(0, Host(emptyList(), saved).page)
    }
}
