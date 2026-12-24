package id.startapp.domain.auth

import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.auth.entity.TwoFactorStatus
import id.startapp.domain.types.Result

/** The signed-in person's two-factor sign-in. Backup codes are answered once and never again. */
interface TwoFactorSettings {

    suspend fun status(): Result<TwoFactorStatus>

    /** Starts, or restarts, enrolment. It takes effect with [confirmEnrolment]. */
    suspend fun startEnrolment(): Result<TwoFactorSetup>

    /** @return the backup codes */
    suspend fun confirmEnrolment(code: String): Result<List<String>>

    /** @return new backup codes; the old ones stop working */
    suspend fun newBackupCodes(code: String): Result<List<String>>

    suspend fun turnOff(factor: SecondFactor): Result<Unit>
}
