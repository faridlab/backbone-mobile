package id.startapp.presentation.screens.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/**
 * There is no intro screen yet, so the pages are passed over without being recorded as seen.
 * The screen that shows [OnboardingComponent.pages] belongs here and ends with
 * [OnboardingComponent.finish].
 */
@Composable
fun OnboardingScreen(component: OnboardingComponent) {
    LaunchedEffect(component) { component.passOver() }
}
