package id.startapp.infrastructure.auth

/**
 * Cross-platform biometric authentication manager.
 *
 * Asks the person holding the device for a fingerprint or face match.
 *
 * Platform implementations:
 * - Android: BiometricPrompt API (AndroidX Biometric)
 * - iOS: LAContext (LocalAuthentication - Face ID / Touch ID)
 */
expect class BiometricAuthManager() {

    /**
     * Check if biometric authentication is available on the device.
     */
    fun isAvailable(): Boolean

    /**
     * Authenticate using biometric (fingerprint/face).
     *
     * @param reason Localized reason string shown to the user
     * @return true if authentication succeeded, false otherwise
     */
    suspend fun authenticate(reason: String): Boolean
}
