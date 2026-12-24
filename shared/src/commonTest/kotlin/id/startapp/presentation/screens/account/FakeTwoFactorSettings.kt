package id.startapp.presentation.screens.account

import id.startapp.domain.auth.TwoFactorSettings
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.auth.entity.TwoFactorStatus
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result

class FakeTwoFactorSettings : TwoFactorSettings {

    var enrolled = false
    var statusFailure: NetworkError? = null

    /** While set, every change is refused with it. */
    var refusal: NetworkError? = null
    var turnedOffWith: SecondFactor? = null
    val calls = mutableListOf<String>()

    private fun <T> change(call: String, value: () -> T): Result<T> {
        calls += call
        return refusal?.let { Result.Error(it) } ?: Result.Success(value())
    }

    override suspend fun status(): Result<TwoFactorStatus> =
        statusFailure?.let { Result.Error(it) }
            ?: Result.Success(TwoFactorStatus(enrolled, if (enrolled) CODES_LEFT else 0))

    override suspend fun startEnrolment() = change("start") { SETUP }

    override suspend fun confirmEnrolment(code: String) = change("confirm") {
        enrolled = true
        CODES
    }

    override suspend fun newBackupCodes(code: String) = change("renew") { CODES }

    override suspend fun turnOff(factor: SecondFactor) = change("off") {
        enrolled = false
        turnedOffWith = factor
    }

    companion object {
        private const val CODES_LEFT = 10
        val SETUP = TwoFactorSetup("SECRETKEY", "otpauth://totp/x")
        val CODES = listOf("backup-1", "backup-2")
    }
}
