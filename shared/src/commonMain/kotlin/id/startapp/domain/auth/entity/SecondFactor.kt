package id.startapp.domain.auth.entity

/** What proves the second step of a two-factor sign-in. */
sealed interface SecondFactor {

    /** The six digits an authenticator app shows now. */
    data class AuthenticatorCode(val value: String) : SecondFactor

    /** One of the single-use codes saved when two-factor sign-in was set up. */
    data class BackupCode(val value: String) : SecondFactor
}
