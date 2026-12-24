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
        if (token.length != 6 || !token.all { it.isDigit() }) {
            return Result.Error(
                NetworkError.ValidationError(mapOf("token" to "error.code_six_digits"))
            )
        }

        // Use PasswordValidator for consistent password requirements
        val passwordResult = PasswordValidator.validate(newPassword)
        if (passwordResult is PasswordValidator.ValidationResult.Invalid) {
            return Result.Error(
                NetworkError.ValidationError(
                    mapOf("password" to passwordResult.errors.first().key)
                )
            )
        }

        if (newPassword != confirmPassword) {
            return Result.Error(
                NetworkError.ValidationError(mapOf("confirmPassword" to "auth.error.password_mismatch"))
            )
        }
        return authRepository.resetPassword(email, token, newPassword, confirmPassword)
    }
}
