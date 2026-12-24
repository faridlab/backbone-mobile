package id.startapp.presentation.screens.main

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.navigate
import com.arkivanov.decompose.router.stack.pop
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.backhandler.BackCallback
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.backhandler.BackHandler
import com.arkivanov.essenty.statekeeper.SerializableContainer
import id.startapp.presentation.navigation.PendingAction
import id.startapp.presentation.navigation.popOnBack
import id.startapp.presentation.screens.main.MainComponent.Cover
import id.startapp.presentation.screens.main.MainComponent.CoverChild
import kotlinx.serialization.builtins.ListSerializer

private const val COVERS_KEY = "covers"

/** Above the tabs' own back handling. */
private const val COVER_PRIORITY = 1

/**
 * The full screens above the tabs, saved with the app's state.
 *
 * @param initial what to open with when nothing was saved
 * @param isOffered whether a screen can still be built; an update may have removed one
 */
internal class CoverStack(
    parent: ComponentContext,
    initial: List<Cover>,
    isOffered: (Cover) -> Boolean,
    child: (Cover, ComponentContext) -> CoverChild,
) {
    private val navigation = StackNavigation<Cover>()

    // A dispatcher of their own, so that the full screens go before whatever is open in a tab.
    private val back = BackDispatcher()
    private val context = DefaultComponentContext(parent.lifecycle, parent.stateKeeper, parent.instanceKeeper, back)

    /** Where the full screens' back handling is registered. */
    val backHandler: BackHandler get() = context.backHandler

    val stack: Value<ChildStack<Cover, CoverChild>>

    init {
        handOverBack(parent.backHandler)
        stack = context.childStack(
            source = navigation,
            key = COVERS_KEY,
            saveStack = { SerializableContainer(it, ListSerializer(Cover.serializer())) },
            restoreStack = { saved -> saved.consume(ListSerializer(Cover.serializer()))?.filter(isOffered) },
            initialStack = { listOf(Cover.None) + initial.filter(isOffered) },
            childFactory = child,
        )
        back.popOnBack(stack, ::pop)
    }

    val items: List<Cover> get() = stack.value.items.map { it.configuration }

    /** One that is open already comes to the top instead of opening twice. */
    fun push(cover: Cover) {
        navigation.navigate { it - cover + cover }
    }

    fun pop() {
        navigation.pop()
    }

    fun remove(cover: Cover) {
        navigation.navigate { it - cover }
    }

    fun clear() {
        navigation.navigate { it.take(1) }
    }

    /** Only one sign-in is open at a time, waiting for the last thing asked for. */
    fun openSignIn(pending: PendingAction?) {
        navigation.navigate { covers -> covers.filterNot { it is Cover.SignIn } + Cover.SignIn(pending) }
    }

    /** Hands the system's back button and gesture to the full screens while one is open. */
    private fun handOverBack(parent: BackHandler) {
        val callback = BackCallback(
            isEnabled = false,
            priority = COVER_PRIORITY,
            onBackStarted = { back.startPredictiveBack(it) },
            onBackProgressed = { back.progressPredictiveBack(it) },
            onBackCancelled = { back.cancelPredictiveBack() },
            onBack = { back.back() },
        )
        back.addEnabledChangedListener { callback.isEnabled = it }
        parent.register(callback)
    }
}
