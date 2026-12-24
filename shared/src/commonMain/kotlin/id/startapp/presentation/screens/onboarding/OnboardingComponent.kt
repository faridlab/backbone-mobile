package id.startapp.presentation.screens.onboarding

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.value.MutableValue
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.backhandler.BackCallback
import id.startapp.presentation.shell.OnboardingPage
import kotlinx.serialization.builtins.serializer

private const val PAGE_KEY = "page"

/**
 * The intro pages and which of them shows. Back goes to the page before.
 *
 * @property finish records that the pages were seen and moves on; both skipping and reaching the end call it
 */
class OnboardingComponent(
    componentContext: ComponentContext,
    val pages: List<OnboardingPage>,
    val finish: () -> Unit,
) : ComponentContext by componentContext {

    private val current = MutableValue(within(stateKeeper.consume(PAGE_KEY, Int.serializer()) ?: 0))

    /** The index in [pages] of the page that shows. */
    val page: Value<Int> = current

    private val previous = BackCallback(isEnabled = false) { show(current.value - 1) }

    init {
        stateKeeper.register(PAGE_KEY, Int.serializer()) { current.value }
        backHandler.register(previous)
        current.subscribe { previous.isEnabled = it > 0 }
    }

    /** Shows the page at [page], or the nearest there is. */
    fun show(page: Int) {
        current.value = within(page)
    }

    // An update of the app may have left fewer pages than the saved one, or none.
    private fun within(page: Int) = page.coerceIn(0, maxOf(pages.lastIndex, 0))
}
