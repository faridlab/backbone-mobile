package id.startapp.application.validators

/**
 * Password validation requirements and rules.
 *
 * Enforces strong password policies for user security.
 *
 * Security Best Practices:
 * - Password values are NEVER included in error messages
 * - Password values are NEVER logged - use maskPassword() for debugging
 * - Error messages describe requirements only, never actual password content
 * - Validation results contain error codes, not the password itself
 */
object PasswordValidator {

    /** Minimum password length, counted in bytes as the backend counts it. */
    const val MIN_LENGTH = 8

    /**
     * Mask character for hiding password content in logs/debug output.
     */
    private const val MASK_CHAR = '*'

    /**
     * Result of password validation.
     *
     * Security Note: This result type never contains the password value itself
     * to prevent accidental exposure in logs, error messages, or debug output.
     */
    sealed class ValidationResult {
        data object Valid : ValidationResult()
        data class Invalid(val errors: List<PasswordError>) : ValidationResult()
    }

    /** A rule the backend refuses a new password by. [key] is its sentence in the words table. */
    enum class PasswordError(val key: String) {
        TOO_SHORT("auth.error.password_short"),
        NO_LETTER("auth.error.password_letter"),
        NO_DIGIT("auth.error.password_digit"),
    }

    /**
     * Validate a password by the backend's rules: long enough, with a letter and an ASCII digit.
     * The backend asks for nothing more, so neither does the app.
     *
     * @param password The password to validate
     * @return ValidationResult indicating success or specific errors
     */
    fun validate(password: String): ValidationResult {
        val errors = mutableListOf<PasswordError>()

        if (password.encodeToByteArray().size < MIN_LENGTH) {
            errors.add(PasswordError.TOO_SHORT)
        }
        if (password.none { it.isLetter() }) {
            errors.add(PasswordError.NO_LETTER)
        }
        if (password.none { it in '0'..'9' }) {
            errors.add(PasswordError.NO_DIGIT)
        }

        return if (errors.isEmpty()) ValidationResult.Valid else ValidationResult.Invalid(errors)
    }

    /**
     * Check if a password meets minimum requirements.
     *
     * @param password The password to check
     * @return true if valid, false otherwise
     */
    fun isValid(password: String): Boolean {
        return validate(password) is ValidationResult.Valid
    }

    /**
     * Mask a password for safe logging/debugging.
     *
     * Always use this function when logging password-related operations.
     * Never log the actual password value.
     *
     * Usage:
     * ```
     * println("Validating password: ${maskPassword(password)}")
     * ```
     *
     * @param password The password to mask
     * @param showLength If true, show length in format "**** (8 chars)"
     * @return Masked password string
     */
    fun maskPassword(password: String?, showLength: Boolean = false): String {
        if (password == null) return "null"
        val masked = MASK_CHAR.toString().repeat(password.length.coerceAtMost(8))
        return if (showLength) "$masked (${password.length} chars)" else masked
    }

    /**
     * Check if two password values match without exposing them in error messages.
     *
     * Use this for password confirmation checks.
     *
     * @param password The password
     * @param confirmation The confirmation password
     * @return true if passwords match, false otherwise
     */
    fun passwordsMatch(password: String, confirmation: String): Boolean {
        return password == confirmation
    }
}
