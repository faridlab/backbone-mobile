package id.startapp.application.usecases.auth

import id.startapp.application.validators.PasswordValidator
import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result

/**
 * Changes the signed-in person's password. What cannot be sent is reported by field, as a key of
 * the words table.
 */
class ChangePasswordUseCase(
    private val authRepository: AuthRepository
) {

    suspend operator fun invoke(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit> {
        val refused = PasswordValidator.validate(newPassword) as? PasswordValidator.ValidationResult.Invalid
        val problem = when {
            currentPassword.isEmpty() -> "currentPassword" to "error.password_required"
            refused != null -> "password" to refused.errors.first().key
            newPassword != confirmPassword -> "confirmPassword" to "auth.error.password_mismatch"
            else -> null
        }
        return if (problem != null) {
            Result.Error(NetworkError.ValidationError(mapOf(problem)))
        } else {
            authRepository.changePassword(currentPassword, newPassword, confirmPassword)
        }
    }
}
