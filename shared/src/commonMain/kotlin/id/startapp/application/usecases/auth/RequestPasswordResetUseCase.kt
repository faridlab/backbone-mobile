package id.startapp.application.usecases.auth

import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result

/**
 * Use case for requesting a password reset email.
 *
 * Validates the email format before delegating to the repository.
 */
class RequestPasswordResetUseCase(
    private val authRepository: AuthRepository
) {

    companion object {
        private val emailRegex = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    }

    /**
     * Execute the request password reset use case.
     *
     * @param email User's email address
     * @return Result indicating success or failure
     */
    suspend operator fun invoke(email: String): Result<Unit> {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || !emailRegex.matches(trimmedEmail)) {
            return Result.Error(
                NetworkError.ValidationError(mapOf("email" to if (trimmedEmail.isBlank()) "error.email_required" else "error.email_invalid"))
            )
        }
        return authRepository.requestPasswordReset(trimmedEmail)
    }
}
