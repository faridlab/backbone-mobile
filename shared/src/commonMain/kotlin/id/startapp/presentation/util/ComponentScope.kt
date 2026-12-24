package id.startapp.presentation.util

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.essenty.lifecycle.doOnDestroy
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel

/** A scope on [context] that ends with the component. */
internal fun ComponentContext.scope(context: CoroutineContext): CoroutineScope {
    val scope = CoroutineScope(context + Job())
    lifecycle.doOnDestroy { scope.cancel() }
    return scope
}
