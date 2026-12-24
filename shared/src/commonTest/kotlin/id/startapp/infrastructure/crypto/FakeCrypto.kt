package id.startapp.infrastructure.crypto

/** Turns text around instead of encrypting it, because the real keys need a device or an app. */
class FakeCrypto {
    var keyAvailable = true

    /** Encrypted text that no key can decrypt. */
    var unreadable: String? = null

    fun cipher() = RecordCipher(::encrypt, ::decrypt)

    fun encrypt(text: String): String = turn(text)

    fun decrypt(text: String): String {
        check(text != unreadable) { "unreadable" }
        return turn(text)
    }

    private fun turn(text: String): String {
        check(keyAvailable) { "no key" }
        return text.reversed()
    }
}
