package id.startapp.infrastructure.crypto

import id.startapp.infrastructure.storage.Keychain
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreCrypto.CCCrypt
import platform.CoreCrypto.CCHmac
import platform.CoreCrypto.kCCAlgorithmAES
import platform.CoreCrypto.kCCBlockSizeAES128
import platform.CoreCrypto.kCCDecrypt
import platform.CoreCrypto.kCCEncrypt
import platform.CoreCrypto.kCCHmacAlgSHA256
import platform.CoreCrypto.kCCKeySizeAES256
import platform.CoreCrypto.kCCOptionPKCS7Padding
import platform.CoreCrypto.kCCSuccess
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault
import platform.posix.size_tVar
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * iOS implementation of CryptoProvider.
 *
 * Uses CommonCrypto (AES-256-CBC + HMAC-SHA256 encrypt-then-MAC)
 * for secure encryption of sensitive PII in the local cache.
 *
 * The AES and HMAC keys are random, created on first use and kept in the Keychain, so each install
 * has its own keys and none can be read from the app itself.
 *
 * Format: [IV (16 bytes)][ciphertext][HMAC-SHA256 (32 bytes)]
 * Encoded as Base64 for storage.
 */
@OptIn(ExperimentalForeignApi::class, UnsafeNumber::class, ExperimentalEncodingApi::class)
actual class CryptoProvider internal constructor(
    private val loadKey: (name: String) -> String?,
    private val saveKey: (name: String, key: String) -> Unit,
) {

    actual constructor() : this(Keychain::get, Keychain::set)

    companion object {
        private const val KEY_SIZE = 32    // AES-256
        private const val IV_SIZE = 16     // AES CBC block size
        private const val HMAC_SIZE = 32   // SHA-256
    }

    private val encryptionKey: ByteArray by lazy { getOrCreateKey("cache-encryption-key", KEY_SIZE) }
    private val hmacKey: ByteArray by lazy { getOrCreateKey("cache-hmac-key", HMAC_SIZE) }

    actual fun encrypt(plaintext: String): String {
        val plaintextBytes = plaintext.encodeToByteArray()
        val iv = generateSecureRandom(IV_SIZE)

        val encrypted = aesCbcEncrypt(plaintextBytes, encryptionKey, iv)
            ?: throw IllegalStateException("AES encryption failed")

        // Format: IV + ciphertext + HMAC
        val ivAndCiphertext = iv + encrypted
        val hmac = computeHmac(ivAndCiphertext)

        val combined = ivAndCiphertext + hmac
        return Base64.encode(combined)
    }

    actual fun decrypt(ciphertext: String): String {
        val combined = Base64.decode(ciphertext)
        if (combined.size < IV_SIZE + HMAC_SIZE + 1) {
            throw IllegalStateException("Invalid ciphertext: too short")
        }

        val ivAndCiphertext = combined.copyOfRange(0, combined.size - HMAC_SIZE)
        val storedHmac = combined.copyOfRange(combined.size - HMAC_SIZE, combined.size)

        // Verify HMAC before decrypting (encrypt-then-MAC)
        val computedHmac = computeHmac(ivAndCiphertext)
        if (!storedHmac.contentEquals(computedHmac)) {
            throw IllegalStateException("HMAC verification failed — data may be tampered")
        }

        val iv = ivAndCiphertext.copyOfRange(0, IV_SIZE)
        val encryptedData = ivAndCiphertext.copyOfRange(IV_SIZE, ivAndCiphertext.size)

        val decrypted = aesCbcDecrypt(encryptedData, encryptionKey, iv)
            ?: throw IllegalStateException("AES decryption failed")

        return decrypted.decodeToString()
    }

    private fun aesCbcEncrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray? = memScoped {
        val outputSize = data.size + kCCBlockSizeAES128.toInt()
        val output = ByteArray(outputSize)
        val dataOutMoved = alloc<size_tVar>()

        val status = data.usePinned { dataPinned ->
            key.usePinned { keyPinned ->
                iv.usePinned { ivPinned ->
                    output.usePinned { outputPinned ->
                        CCCrypt(
                            kCCEncrypt.convert(),
                            kCCAlgorithmAES.convert(),
                            kCCOptionPKCS7Padding.convert(),
                            keyPinned.addressOf(0), kCCKeySizeAES256.convert(),
                            ivPinned.addressOf(0),
                            // An empty array has no first element to point to
                            if (data.isEmpty()) null else dataPinned.addressOf(0), data.size.convert(),
                            outputPinned.addressOf(0), outputSize.convert(),
                            dataOutMoved.ptr,
                        )
                    }
                }
            }
        }

        if (status == kCCSuccess) {
            output.copyOfRange(0, dataOutMoved.value.toInt())
        } else null
    }

    private fun aesCbcDecrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray? = memScoped {
        val outputSize = data.size + kCCBlockSizeAES128.toInt()
        val output = ByteArray(outputSize)
        val dataOutMoved = alloc<size_tVar>()

        val status = data.usePinned { dataPinned ->
            key.usePinned { keyPinned ->
                iv.usePinned { ivPinned ->
                    output.usePinned { outputPinned ->
                        CCCrypt(
                            kCCDecrypt.convert(),
                            kCCAlgorithmAES.convert(),
                            kCCOptionPKCS7Padding.convert(),
                            keyPinned.addressOf(0), kCCKeySizeAES256.convert(),
                            ivPinned.addressOf(0),
                            dataPinned.addressOf(0), data.size.convert(),
                            outputPinned.addressOf(0), outputSize.convert(),
                            dataOutMoved.ptr,
                        )
                    }
                }
            }
        }

        if (status == kCCSuccess) {
            output.copyOfRange(0, dataOutMoved.value.toInt())
        } else null
    }

    private fun computeHmac(data: ByteArray): ByteArray {
        val hmac = ByteArray(HMAC_SIZE)
        data.usePinned { dataPinned ->
            hmacKey.usePinned { keyPinned ->
                hmac.usePinned { hmacPinned ->
                    CCHmac(
                        kCCHmacAlgSHA256.convert(),
                        keyPinned.addressOf(0), hmacKey.size.convert(),
                        dataPinned.addressOf(0), data.size.convert(),
                        hmacPinned.addressOf(0),
                    )
                }
            }
        }
        return hmac
    }

    private fun generateSecureRandom(size: Int): ByteArray {
        val bytes = ByteArray(size)
        bytes.usePinned { pinned ->
            val status = SecRandomCopyBytes(kSecRandomDefault, size.convert(), pinned.addressOf(0))
            if (status != errSecSuccess) {
                throw IllegalStateException("SecRandomCopyBytes failed: $status")
            }
        }
        return bytes
    }

    private fun getOrCreateKey(name: String, size: Int): ByteArray {
        loadKey(name)?.let { return Base64.decode(it) }
        return generateSecureRandom(size).also { saveKey(name, Base64.encode(it)) }
    }
}
