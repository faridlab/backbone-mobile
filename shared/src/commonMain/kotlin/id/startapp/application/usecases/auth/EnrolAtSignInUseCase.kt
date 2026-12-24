package id.startapp.application.usecases.auth

import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.domain.types.Result

/** Sets up two-factor sign-in for an account that a policy will not sign in without it. */
class EnrolAtSignInUseCase(
    private val authRepository: AuthRepository
) {

    suspend fun start(mfaToken: String): Result<TwoFactorSetup> =
        authRepository.startTwoFactorEnrolment(mfaToken)

    /** @return the backup codes; the person is signed in */
    suspend fun confirm(mfaToken: String, code: String): Result<List<String>> =
        authRepository.confirmTwoFactorEnrolment(mfaToken, code)
}
