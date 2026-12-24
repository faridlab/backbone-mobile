package id.startapp.infrastructure.crypto

import id.startapp.core.logging.AppLogger

/**
 * Encrypts personal data kept on the device: cached records, unsent changes and conflicts in the local
 * database, and the cached user profile.
 *
 * A failure to encrypt is never answered with readable text: [seal] throws, and nothing is stored.
 */
class RecordCipher(
    private val encrypt: (String) -> String,
    private val decrypt: (String) -> String,
) {
    constructor(provider: CryptoProvider) : this(provider::encrypt, provider::decrypt)

    private val logger = AppLogger.withTag("RecordCipher")

    fun seal(text: String): String = MARK + encrypt(text)

    /**
     * The text that was sealed, or null when it cannot be read, for example because the key is gone.
     *
     * Text without the mark was stored before encryption was in use, and is returned as it is.
     */
    @Suppress("TooGenericExceptionCaught") // Each platform's crypto throws types of its own.
    fun open(stored: String): String? {
        if (!stored.startsWith(MARK)) return stored
        return try {
            decrypt(stored.removePrefix(MARK))
        } catch (e: Exception) {
            logger.e(e) { "A stored record could not be decrypted" }
            null
        }
    }

    private companion object {
        /** Neither JSON nor a number starts like this, so it cannot be mistaken for older text. */
        const val MARK = "enc1:"
    }
}
