package id.startapp.application.usecases.auth

import id.startapp.application.security.RateLimiter
import id.startapp.application.validators.FieldValidators
import id.startapp.application.validators.PasswordValidator
import id.startapp.domain.auth.entity.RegisterResult
import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result

/**
 * Use case for user registration.
 *
 * Validates input fields and registers the user via the repository.
 * Backend automatically sends a verification email on success.
 */
class RegisterUseCase(
    private val authRepository: AuthRepository,
    private val rateLimiter: RateLimiter = RateLimiter.forRegistration()
) {

    /**
     * Execute the registration use case.
     *
     * @param email User's email address (also used as username)
     * @param password User's password
     * @param confirmPassword Password confirmation
     * @return Result containing RegisterResult on success
     */
    suspend operator fun invoke(
        email: String,
        password: String,
        confirmPassword: String
    ): Result<RegisterResult> {
        val emailResult = FieldValidators.validateEmail(email)
        if (emailResult is FieldValidators.EmailResult.Invalid) {
            return Result.Error(
                NetworkError.ValidationError(
                    mapOf("email" to if (email.isBlank()) "error.email_required" else "error.email_invalid")
                )
            )
        }

        val passwordResult = PasswordValidator.validate(password)
        if (passwordResult is PasswordValidator.ValidationResult.Invalid) {
            return Result.Error(
                NetworkError.ValidationError(
                    mapOf("password" to passwordResult.errors.first().key)
                )
            )
        }

        if (password != confirmPassword) {
            return Result.Error(
                NetworkError.ValidationError(mapOf("confirmPassword" to "auth.error.password_mismatch"))
            )
        }

        // After the checks above, so that a form that was never sent does not use up an attempt.
        if (!rateLimiter.allowRequest()) {
            val retryAfterSeconds = (rateLimiter.getRetryAfterMs() / 1000).coerceAtLeast(1)
            return Result.Error(
                NetworkError.TooManyRequests(
                    retryAfterSeconds = retryAfterSeconds.toInt(),
                    // A key of the words table. A longer wait is worded by the screen from the seconds.
                    message = "error.too_many_requests"
                )
            )
        }

        return authRepository.register(email, password, confirmPassword)
    }
}
