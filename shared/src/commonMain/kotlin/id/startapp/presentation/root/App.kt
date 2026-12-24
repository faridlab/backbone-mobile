package id.startapp.presentation.root

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.arkivanov.decompose.extensions.compose.stack.Children
import id.startapp.presentation.screens.home.HomeScreen
import id.startapp.presentation.screens.login.LoginScreen
import id.startapp.presentation.ui.components.feedback.LoadingScreen
import id.startapp.presentation.ui.theme.BackboneTheme
import id.startapp.presentation.words.LocalWords

/** The whole user interface, shared by every platform. */
@Composable
fun App(root: RootComponent) {
    val choice by root.words.choice.collectAsState()
    val language = root.words.language(choice)
    val translator = remember(language) { root.words.translator(language) }
    CompositionLocalProvider(LocalWords provides translator) {
        BackboneTheme {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Children(stack = root.stack) { created ->
                    when (val child = created.instance) {
                        RootComponent.Child.Splash -> LoadingScreen()
                        is RootComponent.Child.Login -> LoginScreen(child.viewModel)
                        is RootComponent.Child.Home -> HomeScreen(child.component)
                    }
                }
            }
        }
    }
}
