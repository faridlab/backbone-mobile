package id.startapp.presentation.screens.onboarding

import com.arkivanov.decompose.ComponentContext
import id.startapp.presentation.shell.OnboardingPage

/**
 * The intro pages.
 *
 * @property finish records that the pages were seen and moves on
 * @property passOver moves on without recording, so that the pages are offered again next time
 */
class OnboardingComponent(
    componentContext: ComponentContext,
    val pages: List<OnboardingPage>,
    val finish: () -> Unit,
    val passOver: () -> Unit,
) : ComponentContext by componentContext
