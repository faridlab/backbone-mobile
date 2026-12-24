package id.startapp.application.usecases.auth

import id.startapp.application.validators.FieldValidators
import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result

/**
 * Use case for resending verification email.
 */
class ResendVerificationUseCase(
    private val authRepository: AuthRepository
) {

    /**
     * Execute the resend verification use case.
     *
     * @param email User's email address
     * @return Result indicating success or failure
     */
    suspend operator fun invoke(email: String): Result<Unit> {
        // The server answers every address the same, so it would not say that this one is no address.
        if (FieldValidators.validateEmail(email) is FieldValidators.EmailResult.Invalid) {
            val problem = if (email.isBlank()) "error.email_required" else "error.email_invalid"
            return Result.Error(NetworkError.ValidationError(mapOf("email" to problem)))
        }
        return authRepository.resendVerification(email)
    }
}
