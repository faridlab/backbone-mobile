package id.startapp.infrastructure.repository

import id.startapp.domain.auth.entity.AuthToken
import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.User
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.network.DefaultTokenRefreshProvider
import id.startapp.infrastructure.sync.SyncTestBed
import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A token shaped like the backend's, naming [userId] in its `sub` claim. */
private fun tokenOf(userId: String): AuthToken {
    val encoder = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
    val payload = encoder.encode("""{"sub":"$userId","email":"$userId@example.com"}""".encodeToByteArray())
    return AuthToken("header.$payload.signature", "refresh-$userId", 900)
}

/** Whose data is on the device decides whether a sign-in keeps or deletes it. */
class SignInDataOwnershipTest {

    private val bed = SyncTestBed()
    private val api = FakeAuthApiClientForRepo()
    private val tokens = FakeTokenStorage()
    private val profiles = UserProfileCache(bed.storage, bed.cipher)
    private val repository = AuthRepositoryImpl(
        authApiClient = api,
        tokenStorage = tokens,
        tokenRefreshProvider = DefaultTokenRefreshProvider(api, tokens),
        profileCache = profiles,
        clearLocalUserData = { bed.localUserData.clear() },
        ownerStorage = bed.storage,
    )

    @AfterTest
    fun tearDown() = bed.close()

    private suspend fun signIn(token: AuthToken): Result<LoginResult> {
        api.loginResult = Result.Success(LoginResult.SignedIn(token))
        return repository.login("me@example.com", "secret")
    }

    /** Ana signs in, leaves an unsent change, and her session ends without a logout. */
    private suspend fun anaLeavesUnsentWork() {
        signIn(tokenOf("ana"))
        profiles.put(User(id = "ana", username = "ana", email = "ana@example.com"))
        bed.queue("unsent")
        tokens.clearToken()
    }

    @Test
    fun `the same user keeps unsent changes`() = runTest {
        anaLeavesUnsentWork()

        signIn(tokenOf("ana"))

        assertEquals(1, bed.outboxDao.countPending())
        assertNotNull(profiles.getStale())
        assertEquals("refresh-ana", tokens.getRefreshToken())
    }

    @Test
    fun `a different user finds nothing of the previous one`() = runTest {
        anaLeavesUnsentWork()

        signIn(tokenOf("budi"))

        assertEquals(0, bed.outboxDao.countPending())
        assertNull(profiles.getStale())
        assertEquals("refresh-budi", tokens.getRefreshToken())
    }

    @Test
    fun `a token that names no user clears`() = runTest {
        anaLeavesUnsentWork()

        signIn(AuthToken("not-a-jwt", "refresh", 900))

        assertEquals(0, bed.outboxDao.countPending())
    }

    @Test
    fun `data of an unnamed user is not handed to the next one`() = runTest {
        anaLeavesUnsentWork()
        signIn(AuthToken("not-a-jwt", "refresh", 900))
        bed.queue("theirs")

        signIn(tokenOf("ana"))

        assertEquals(0, bed.outboxDao.countPending())
    }

    @Test
    fun `the second step applies the same rule`() = runTest {
        anaLeavesUnsentWork()
        api.mfaResult = Result.Success(tokenOf("budi"))

        repository.completeMfaLogin("m", SecondFactor.AuthenticatorCode("123456"))

        assertEquals(0, bed.outboxDao.countPending())
        assertEquals("refresh-budi", tokens.getRefreshToken())
    }

    @Test
    fun `nobody is signed in when the previous data cannot be deleted`() = runTest {
        anaLeavesUnsentWork()
        bed.close()

        assertIs<NetworkError.DatabaseError>(assertIs<Result.Error>(signIn(tokenOf("budi"))).error)
        assertNull(tokens.getRefreshToken())
    }
}
