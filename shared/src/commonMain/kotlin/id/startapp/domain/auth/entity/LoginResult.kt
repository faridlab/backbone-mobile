package id.startapp.domain.auth.entity

/**
 * What a correct email and password lead to.
 */
sealed interface LoginResult {

    /** The user is signed in. */
    data class SignedIn(val token: AuthToken) : LoginResult

    /**
     * The password was right, but the account also needs a second factor. No session exists yet.
     *
     * @property mfaToken Short-lived credential that names this sign-in attempt in the second step;
     * keep it in memory only
     * @property expiresIn Seconds until [mfaToken] stops working
     */
    data class TwoFactorRequired(val mfaToken: String, val expiresIn: Long) : LoginResult
}
