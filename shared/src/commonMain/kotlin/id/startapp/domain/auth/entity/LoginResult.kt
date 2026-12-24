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

    /**
     * The password was right, but a policy requires two-factor sign-in to be set up first. No
     * session exists yet.
     *
     * @property mfaToken Short-lived credential for the enrolment; keep it in memory only
     * @property expiresIn Seconds until [mfaToken] stops working
     */
    data class TwoFactorSetupRequired(val mfaToken: String, val expiresIn: Long) : LoginResult {
        // The default would print the token.
        override fun toString(): String = "TwoFactorSetupRequired"
    }

    /** The password was right, but the email address is not verified yet. No session exists. */
    data object EmailNotVerified : LoginResult
}
