package id.startapp.presentation.resource

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.arkivanov.decompose.extensions.compose.stack.Children
import com.arkivanov.decompose.extensions.compose.stack.animation.slide
import com.arkivanov.decompose.extensions.compose.stack.animation.stackAnimation

/** The screen [component] is on. */
@Composable
fun <E : Any, F : Any> ResourceContent(component: ResourceComponent<E, F>, modifier: Modifier = Modifier) {
    Children(
        stack = component.stack,
        modifier = modifier.fillMaxSize(),
        animation = stackAnimation(slide()),
    ) { child ->
        @Suppress("UNCHECKED_CAST") // The component only builds children of its own resource's types.
        when (val screen = child.instance) {
            is ResourceComponent.Child.List<*> ->
                ResourceListScreen(component, screen.viewModel as ResourceListViewModel<E>)
            is ResourceComponent.Child.Detail<*> ->
                ResourceDetailScreen(component, screen.viewModel as ResourceDetailViewModel<E>)
            is ResourceComponent.Child.Form<*, *> ->
                ResourceFormScreen(component, screen.viewModel)
        }
    }
}
