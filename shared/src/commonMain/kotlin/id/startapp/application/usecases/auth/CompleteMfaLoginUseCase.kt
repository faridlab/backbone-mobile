package id.startapp.application.usecases.auth

import id.startapp.domain.auth.entity.AuthToken
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result

/**
 * Second step of a sign-in for an account with two-factor sign-in. A code refused here is reported
 * as a key of the words table.
 */
class CompleteMfaLoginUseCase(
    private val authRepository: AuthRepository
) {

    /**
     * @param mfaToken The token the password step answered with
     * @param factor An authenticator code or a backup code; surrounding spaces are ignored
     */
    suspend operator fun invoke(mfaToken: String, factor: SecondFactor): Result<AuthToken> {
        val trimmed = when (factor) {
            is SecondFactor.AuthenticatorCode -> SecondFactor.AuthenticatorCode(factor.value.trim())
            is SecondFactor.BackupCode -> SecondFactor.BackupCode(factor.value.trim())
        }
        val problem = when (trimmed) {
            is SecondFactor.AuthenticatorCode ->
                "error.code_six_digits".takeUnless {
                    trimmed.value.length == CODE_LENGTH && trimmed.value.all(Char::isDigit)
                }
            is SecondFactor.BackupCode -> "error.backup_code_required".takeIf { trimmed.value.isEmpty() }
        }
        return if (problem != null) {
            Result.Error(NetworkError.ValidationError(mapOf("code" to problem)))
        } else {
            authRepository.completeMfaLogin(mfaToken, trimmed)
        }
    }

    private companion object {
        const val CODE_LENGTH = 6
    }
}
