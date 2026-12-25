package id.startapp.presentation.screens.auth

import androidx.compose.runtime.Composable
import com.arkivanov.decompose.extensions.compose.stack.Children
import id.startapp.presentation.navigation.backGestureAnimation
import id.startapp.presentation.screens.login.LoginScreen

@Composable
fun AuthScreen(component: AuthComponent) {
    Children(
        stack = component.stack,
        animation = backGestureAnimation(component.backHandler, component::back),
    ) { created ->
        when (val child = created.instance) {
            is AuthComponent.Child.Login -> LoginScreen(child.viewModel, child.links, component.onCancel)
            is AuthComponent.Child.Form -> AuthFormScreen(child.viewModel, child.back, child.intro, child.termsUrl)
            is AuthComponent.Child.Custom -> child.content.Content()
        }
    }
}
