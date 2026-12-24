package id.startapp.presentation.screens.onboarding

import id.startapp.infrastructure.storage.KeyValueStorage
import id.startapp.presentation.shell.OnboardingPage

private const val SEEN_KEY = "onboarding_seen"

/** Whether this device still has to be shown the intro [pages]. Signing out does not reset it. */
class Onboarding(val pages: List<OnboardingPage>, private val storage: KeyValueStorage) {

    suspend fun isNeeded(): Boolean = pages.isNotEmpty() && storage.getBoolean(SEEN_KEY) != true

    suspend fun markSeen() {
        storage.putBoolean(SEEN_KEY, true)
    }
}
