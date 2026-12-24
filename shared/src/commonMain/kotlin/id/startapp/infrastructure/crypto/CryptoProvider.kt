package id.startapp.infrastructure.crypto

/**
 * Encrypts text with a key that only this install of the app has.
 *
 * - Android: AES-256-GCM, with the key in the Android Keystore
 * - iOS: AES-256-CBC with an HMAC-SHA256, with the keys in the Keychain
 */
expect class CryptoProvider() {

    /** Encrypts [plaintext] with a fresh random IV. The result is Base64 text. */
    fun encrypt(plaintext: String): String

    /** Reverses [encrypt]. Throws when the text was changed or was encrypted with another key. */
    fun decrypt(ciphertext: String): String
}
