package id.startapp.application.usecases.auth

import id.startapp.application.validators.PasswordValidator
import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result

/**
 * Use case for resetting a password with an OTP token.
 *
 * Validates the OTP token format and password strength before delegating to the repository.
 */
class ResetPasswordUseCase(
    private val authRepository: AuthRepository
) {

    /**
     * Execute the reset password use case.
     *
     * @param email The address the code was mailed to
     * @param token The 6-digit OTP code from email
     * @param newPassword The new password
     * @param confirmPassword Password confirmation (must match newPassword)
     * @return Result indicating success or failure
     */
    suspend operator fun invoke(
        email: String,
        token: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit> {
        problemWith(email, token, newPassword, confirmPassword)?.let {
            return Result.Error(NetworkError.ValidationError(mapOf(it)))
        }
        return authRepository.resetPassword(email, token, newPassword, confirmPassword)
    }

    /** The field that cannot be sent and why, as a key of the words table; null when all can. */
    private fun problemWith(
        email: String,
        token: String,
        newPassword: String,
        confirmPassword: String
    ): Pair<String, String>? {
        val refused = PasswordValidator.validate(newPassword) as? PasswordValidator.ValidationResult.Invalid
        return when {
            email.isBlank() -> "email" to "error.email_required"
            token.length != 6 || !token.all { it.isDigit() } -> "token" to "error.code_six_digits"
            refused != null -> "password" to refused.errors.first().key
            newPassword != confirmPassword -> "confirmPassword" to "auth.error.password_mismatch"
            else -> null
        }
    }
}
