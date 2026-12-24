package id.startapp.domain.auth.entity

/**
 * What an authenticator app needs to start producing codes. Shown once and kept in memory only.
 *
 * @property secret the key to type or paste into the app
 * @property otpauthUrl an address that opens an authenticator app with the key filled in
 */
data class TwoFactorSetup(val secret: String, val otpauthUrl: String) {
    // The default would print the secret.
    override fun toString(): String = "TwoFactorSetup"
}

/** @property backupCodesRemaining how many single-use codes still work */
data class TwoFactorStatus(val enrolled: Boolean, val backupCodesRemaining: Int)
