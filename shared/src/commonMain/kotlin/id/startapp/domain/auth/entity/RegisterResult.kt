package id.startapp.domain.auth.entity

/**
 * Domain model for an accepted registration.
 *
 * The backend answers the same for a new address and for one that already has an account, so
 * that nobody can find out who is registered. The result therefore carries only its [message].
 */
data class RegisterResult(
    val email: String,
    val message: String
)
