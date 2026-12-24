package id.startapp.presentation.navigation

import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.pop
import com.arkivanov.decompose.router.stack.pushNew
import com.arkivanov.essenty.backhandler.BackCallback
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.resume
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.serializer

class BackGestureTest {

    private val back = BackDispatcher()
    private val context = DefaultComponentContext(LifecycleRegistry().apply { resume() }, backHandler = back)
    private val navigation = StackNavigation<String>()
    private val stack = context.childStack(
        source = navigation,
        serializer = String.serializer(),
        initialConfiguration = "list",
        childFactory = { config, childContext -> config to childContext },
    )
    private val taken = mutableListOf<String>()

    init {
        context.backHandler.popOnBack(stack) { navigation.pop() }
    }

    private val shown get() = stack.value.active.configuration

    @Test
    fun `back leaves the top screen and then nothing`() {
        assertFalse(back.back())
        navigation.pushNew("detail")

        assertTrue(back.back())

        assertEquals("list", shown)
        assertFalse(back.back())
    }

    @Test
    fun `the gesture goes before the plain pop and behind a screen's own back`() {
        YieldingBackHandler(context.backHandler).register(BackCallback { taken += "gesture" })
        navigation.pushNew("detail")
        back.back()
        assertEquals(listOf("gesture"), taken)

        val own = BackCallback { taken += "screen" }
        stack.value.active.instance.second.backHandler.register(own)
        back.back()

        assertEquals(listOf("gesture", "screen"), taken)
        assertEquals("detail", shown)
    }
}
