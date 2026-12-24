package id.startapp.presentation.root

import id.startapp.domain.types.Result
import id.startapp.infrastructure.storage.KeyValueStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull

private const val SIGNED_IN_KEY = "session_signed_in"

/**
 * Whether somebody is signed in, as the screens see it.
 *
 * @param signedIn null while the stored session is still being looked up
 */
class Session(signedIn: Boolean? = true) {
    private val current = MutableStateFlow(signedIn == true)
    private val isKnown = MutableStateFlow(signedIn != null)

    val isSignedIn: StateFlow<Boolean> = current

    /** The answer once it is known, and each change of it. */
    val changes: Flow<Boolean> = combine(isKnown, current) { known, value -> value.takeIf { known } }
        .filterNotNull()
        .distinctUntilChanged()

    fun set(signedIn: Boolean) {
        current.value = signedIn
        isKnown.value = true
    }
}

/**
 * What an app that guests may use needs for ending a session without leaving the screen.
 *
 * @param clearUserData removes what signing out removes
 */
class GuestAccess(
    private val clearUserData: suspend () -> Result<Unit>,
    private val storage: KeyValueStorage,
) {
    suspend fun signedIn() {
        storage.putBoolean(SIGNED_IN_KEY, true)
    }

    suspend fun signedOut() {
        storage.putBoolean(SIGNED_IN_KEY, false)
    }

    /** True when the last thing seen was a session, so that finding none now means it ended unnoticed. */
    suspend fun wasSignedIn(): Boolean = storage.getBoolean(SIGNED_IN_KEY) == true

    /** Removes the data of the session that ended. If that fails it is tried again at the next start. */
    suspend fun endSession() {
        if (clearUserData() is Result.Success) signedOut()
    }
}
