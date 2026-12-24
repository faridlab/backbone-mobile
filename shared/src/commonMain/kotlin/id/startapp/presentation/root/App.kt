package id.startapp.presentation.root

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.arkivanov.decompose.extensions.compose.stack.Children
import id.startapp.presentation.appearance.SystemBarsAppearance
import id.startapp.presentation.appearance.ThemeMode
import id.startapp.presentation.screens.auth.AuthScreen
import id.startapp.presentation.screens.main.MainScreen
import id.startapp.presentation.screens.onboarding.OnboardingScreen
import id.startapp.presentation.shell.Brand
import id.startapp.presentation.shell.BrandTheme
import id.startapp.presentation.ui.components.feedback.LoadingIndicator
import id.startapp.presentation.words.LocalWords

/** The whole user interface, shared by every platform. */
@Composable
fun App(root: RootComponent) {
    // Nothing is drawn until the saved appearance is read, so that no other colours flash first.
    val mode = root.appearance.choice.collectAsState().value ?: return
    val shownMode = if (root.brand.lightOnly) ThemeMode.Light else mode
    val dark = shownMode.isDark(isSystemInDarkTheme())
    SystemBarsAppearance(shownMode, dark)
    val choice by root.words.choice.collectAsState()
    val language = root.words.language(choice)
    val translator = remember(language) { root.words.translator(language) }
    CompositionLocalProvider(LocalWords provides translator) {
        BrandTheme(root.brand, dark) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Children(stack = root.stack) { created ->
                    when (val child = created.instance) {
                        RootComponent.Child.Splash -> Splash(root.brand)
                        is RootComponent.Child.Onboarding -> OnboardingScreen(child.component)
                        is RootComponent.Child.Auth -> AuthScreen(child.component)
                        is RootComponent.Child.Main -> MainScreen(child.component)
                    }
                }
            }
        }
    }
}

@Composable
private fun Splash(brand: Brand) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        brand.logo?.invoke()
        Text(text = brand.name, style = MaterialTheme.typography.headlineMedium)
        LoadingIndicator(Modifier.padding(top = 24.dp))
    }
}
