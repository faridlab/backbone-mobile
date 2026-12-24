package id.startapp.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.arkivanov.decompose.extensions.compose.stack.animation.StackAnimation
import com.arkivanov.decompose.extensions.compose.stack.animation.predictiveback.predictiveBackAnimation
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.backhandler.BackCallback
import com.arkivanov.essenty.backhandler.BackHandler

/** Below the priority of a screen's own back handling, which therefore comes first. */
private const val GESTURE_PRIORITY = -1

/** Below the gesture, which takes over from this while the stack is on screen. */
private const val POP_PRIORITY = -2

/**
 * Calls [pop] on back while [stack] has a screen to leave and the screen on top does not handle
 * back itself. Used instead of `childStack(handleBackButton = true)` for a stack that
 * [backGestureAnimation] draws, so that the gesture can sit between the two.
 */
internal fun <C : Any, T : Any> BackHandler.popOnBack(stack: Value<ChildStack<C, T>>, pop: () -> Unit) {
    val callback = BackCallback(isEnabled = false, priority = POP_PRIORITY, onBack = pop)
    register(callback)
    stack.subscribe { callback.isEnabled = it.backStack.isNotEmpty() }
}

/**
 * Lets the back gesture drag the top screen of a stack away. A screen that handles back itself
 * keeps doing so, without the drag. The stack needs [popOnBack] on the same [backHandler].
 *
 * @param fallback how screens change otherwise; null changes them at once
 */
@Composable
internal fun <C : Any, T : Any> backGestureAnimation(
    backHandler: BackHandler,
    onBack: () -> Unit,
    fallback: StackAnimation<C, T>? = null,
): StackAnimation<C, T> = remember(backHandler) {
    predictiveBackAnimation(
        backHandler = YieldingBackHandler(backHandler),
        fallbackAnimation = fallback,
        onBack = onBack,
    )
}

/** Registers callbacks behind those of the screens themselves. */
internal class YieldingBackHandler(private val delegate: BackHandler) : BackHandler by delegate {
    override fun register(callback: BackCallback) {
        callback.priority = GESTURE_PRIORITY
        delegate.register(callback)
    }
}
