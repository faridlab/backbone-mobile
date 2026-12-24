package id.startapp.infrastructure.repository

import id.startapp.infrastructure.network.api.EnrolledSignIn
import id.startapp.domain.auth.entity.TwoFactorSetup
import id.startapp.domain.auth.entity.AuthToken
import id.startapp.domain.auth.entity.LoginResult
import id.startapp.domain.auth.entity.RegisterResult
import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.auth.entity.User
import id.startapp.domain.auth.entity.VerifyEmailResult
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.crypto.FakeCrypto
import id.startapp.infrastructure.network.DefaultTokenRefreshProvider
import id.startapp.infrastructure.network.api.AuthApi
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tests for [AuthRepositoryImpl].
 *
 * Uses [FakeAuthApiClientForRepo] (configurable fake) and [FakeTokenStorage]
 * to test repository logic: token persistence, cache integration, error handling.
 */
class AuthRepositoryImplTest {

    private val testToken = AuthToken(
        accessToken = "access-123",
        refreshToken = "refresh-456",
        expiresIn = 3600
    )

    private val testUser = User(
        id = "user-123",
        username = "testuser",
        email = "test@example.com"
    )

    private fun createRepo(
        apiClient: FakeAuthApiClientForRepo = FakeAuthApiClientForRepo(),
        tokenStorage: FakeTokenStorage = FakeTokenStorage(),
        profileCache: UserProfileCache? = null,
        clearLocalUserData: suspend () -> Result<Unit> = { Result.Success(Unit) }
    ): Triple<AuthRepositoryImpl, FakeAuthApiClientForRepo, FakeTokenStorage> {
        val repo = AuthRepositoryImpl(
            authApiClient = apiClient,
            tokenStorage = tokenStorage,
            tokenRefreshProvider = DefaultTokenRefreshProvider(apiClient, tokenStorage),
            profileCache = profileCache,
            clearLocalUserData = clearLocalUserData
        )
        return Triple(repo, apiClient, tokenStorage)
    }

    // ========================
    // login
    // ========================

    @Test
    fun `login stores token on success`() = runTest {
        val api = FakeAuthApiClientForRepo(loginResult = Result.Success(LoginResult.SignedIn(testToken)))
        val (repo, _, tokenStorage) = createRepo(apiClient = api)

        val result = repo.login("test@example.com", "password")
        assertIs<Result.Success<LoginResult>>(result)
        assertEquals("access-123", assertIs<LoginResult.SignedIn>(result.data).token.accessToken)
        assertEquals(1, tokenStorage.storeCallCount)
        assertNotNull(tokenStorage.storedToken)
    }

    @Test
    fun `login does not store token on failure`() = runTest {
        val api = FakeAuthApiClientForRepo(
            loginResult = Result.Error(NetworkError.Unauthorized())
        )
        val (repo, _, tokenStorage) = createRepo(apiClient = api)

        val result = repo.login("test@example.com", "wrong")
        assertIs<Result.Error>(result)
        assertEquals(0, tokenStorage.storeCallCount)
        assertNull(tokenStorage.storedToken)
    }

    @Test
    fun `login returns server error`() = runTest {
        val api = FakeAuthApiClientForRepo(
            loginResult = Result.Error(NetworkError.ServerError(500))
        )
        val (repo, _, _) = createRepo(apiClient = api)

        val result = repo.login("test@example.com", "password")
        assertIs<Result.Error>(result)
        assertIs<NetworkError.ServerError>(result.error)
    }

    @Test
    fun `login stores nothing while a second factor is still needed`() = runTest {
        val api = FakeAuthApiClientForRepo(
            loginResult = Result.Success(LoginResult.TwoFactorRequired("mfa-token", 300))
        )
        val (repo, _, tokenStorage) = createRepo(apiClient = api)

        val result = repo.login("test@example.com", "password")

        assertIs<Result.Success<LoginResult>>(result)
        assertIs<LoginResult.TwoFactorRequired>(result.data)
        assertNull(tokenStorage.storedToken)
    }

    @Test
    fun `enrolment during sign-in stores the session and hands on the backup codes`() = runTest {
        val (repo, _, tokenStorage) = createRepo()

        val result = repo.confirmTwoFactorEnrolment("m", "123456")

        assertEquals(listOf("a1", "b2"), result.getOrThrow())
        assertEquals("mfa-access", tokenStorage.storedToken?.accessToken)
    }

    // ========================
    // logout
    // ========================

    @Test
    fun `logout clears token storage`() = runTest {
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken }
        val (repo, _, _) = createRepo(tokenStorage = tokenStorage)

        val result = repo.logout()
        assertIs<Result.Success<Unit>>(result)
        assertEquals(1, tokenStorage.clearCallCount)
        assertNull(tokenStorage.storedToken)
    }

    @Test
    fun `logout tells the server which session to revoke`() = runTest {
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken }
        val (repo, api, _) = createRepo(tokenStorage = tokenStorage)

        repo.logout()

        assertEquals("refresh-456", api.loggedOutRefreshToken)
        assertEquals(false, api.loggedOutEverywhere)
    }

    @Test
    fun `ending all sessions refreshes first so that the server knows the token it is given`() = runTest {
        // The server answers success to a token it no longer knows and ends nothing then.
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken }
        val (repo, api, _) = createRepo(tokenStorage = tokenStorage)

        assertIs<Result.Success<Unit>>(repo.endAllSessions())

        assertEquals("refreshed-refresh", api.loggedOutRefreshToken)
        assertEquals(true, api.loggedOutEverywhere)
        assertNull(tokenStorage.storedToken)
    }

    @Test
    fun `ending all sessions keeps this one when the server does not confirm`() = runTest {
        val api = FakeAuthApiClientForRepo().apply {
            logoutResult = Result.Error(NetworkError.ConnectivityError())
        }
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken }
        var cleared = 0
        val (repo) = createRepo(
            apiClient = api,
            tokenStorage = tokenStorage,
            clearLocalUserData = {
                cleared++
                Result.Success(Unit)
            },
        )

        assertIs<Result.Error>(repo.endAllSessions())

        assertNotNull(tokenStorage.storedToken)
        assertEquals(0, cleared)
    }

    @Test
    fun `ending all sessions sends no request when the session cannot be refreshed`() = runTest {
        val api = FakeAuthApiClientForRepo(refreshResult = Result.Error(NetworkError.ConnectivityError()))
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken }
        val (repo) = createRepo(apiClient = api, tokenStorage = tokenStorage)

        assertIs<Result.Error>(repo.endAllSessions())

        assertNull(api.loggedOutRefreshToken)
        assertNotNull(tokenStorage.storedToken)
    }

    @Test
    fun `logout clears profile cache`() = runTest {
        val storage = FakeKeyValueStorage()
        val cache = UserProfileCache(storage = storage, cipher = FakeCrypto().cipher())
        cache.put(testUser)
        assertNotNull(cache.get()) // cached

        val (repo, _, _) = createRepo(profileCache = cache)
        repo.logout()

        assertNull(cache.get())
        assertNull(cache.getStale())
    }

    @Test
    fun `logout clears token even if API call throws`() = runTest {
        val api = FakeAuthApiClientForRepo(logoutThrows = true)
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken }
        val (repo, _, _) = createRepo(apiClient = api, tokenStorage = tokenStorage)

        val result = repo.logout()
        assertIs<Result.Success<Unit>>(result) // Always succeeds
        assertNull(tokenStorage.storedToken)
    }

    @Test
    fun `logout clears local user data whether or not the API call works`() = runTest {
        for (apiThrows in listOf(false, true)) {
            var clearCount = 0
            val (repo) = createRepo(
                apiClient = FakeAuthApiClientForRepo(logoutThrows = apiThrows),
                // The API is called only when there is a refresh token to revoke
                tokenStorage = FakeTokenStorage().apply { storedToken = testToken },
                clearLocalUserData = {
                    clearCount++
                    Result.Success(Unit)
                },
            )

            repo.logout()

            assertEquals(1, clearCount)
        }
    }

    @Test
    fun `logout reports local user data it could not clear but still removes the token`() = runTest {
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken }
        val (repo) = createRepo(
            tokenStorage = tokenStorage,
            clearLocalUserData = { Result.Error(NetworkError.DatabaseError()) },
        )

        assertIs<Result.Error>(repo.logout())
        assertNull(tokenStorage.storedToken)
    }

    // ========================
    // changePassword
    // ========================

    @Test
    fun `changing the password names this session and keeps its tokens`() = runTest {
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken }
        val (repo, api, _) = createRepo(tokenStorage = tokenStorage)

        assertIs<Result.Success<Unit>>(repo.changePassword("old", "newSecret1", "newSecret1"))

        assertEquals("refresh-456", api.changedPasswordWith)
        assertEquals(testToken, tokenStorage.storedToken)
    }

    @Test
    fun `changing the password without a stored session sends nothing`() = runTest {
        val (repo, api, _) = createRepo()

        val result = assertIs<Result.Error>(repo.changePassword("old", "newSecret1", "newSecret1"))

        assertIs<NetworkError.Unauthorized>(result.error)
        assertNull(api.changedPasswordWith)
    }

    // ========================
    // refreshToken
    // ========================

    @Test
    fun `refreshToken returns error when no refresh token`() = runTest {
        val (repo, _, _) = createRepo() // tokenStorage has no token

        val result = repo.refreshToken()
        assertIs<Result.Error>(result)
        assertIs<NetworkError.Unauthorized>(result.error)
    }

    @Test
    fun `refreshToken stores new token on success`() = runTest {
        val newToken = AuthToken("new-access", "new-refresh", 7200)
        val api = FakeAuthApiClientForRepo(refreshResult = Result.Success(newToken))
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken }
        val (repo, _, _) = createRepo(apiClient = api, tokenStorage = tokenStorage)

        val result = repo.refreshToken()
        assertIs<Result.Success<AuthToken>>(result)
        assertEquals("new-access", result.data.accessToken)
        assertEquals("new-access", tokenStorage.storedToken?.accessToken)
    }

    @Test
    fun `refreshToken clears token when the server refuses it`() = runTest {
        val api = FakeAuthApiClientForRepo(
            refreshResult = Result.Error(NetworkError.Unauthorized())
        )
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken }
        val (repo, _, _) = createRepo(apiClient = api, tokenStorage = tokenStorage)

        val result = repo.refreshToken()
        assertIs<Result.Error>(result)
        assertNull(tokenStorage.storedToken) // Cleared
    }

    @Test
    fun `refreshToken keeps the session when the server cannot be reached`() = runTest {
        val api = FakeAuthApiClientForRepo(refreshResult = Result.Error(NetworkError.ConnectivityError()))
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken }
        val (repo, _, _) = createRepo(apiClient = api, tokenStorage = tokenStorage)

        assertIs<Result.Error>(repo.refreshToken())
        assertEquals(testToken, tokenStorage.storedToken)
    }

    // ========================
    // getCurrentUser
    // ========================

    @Test
    fun `getCurrentUser returns cached profile when available`() = runTest {
        val storage = FakeKeyValueStorage()
        val cache = UserProfileCache(storage = storage, cipher = FakeCrypto().cipher())
        cache.put(testUser)

        val api = FakeAuthApiClientForRepo() // API should NOT be called
        val (repo, _, _) = createRepo(apiClient = api, profileCache = cache)

        val result = repo.getCurrentUser()
        assertIs<Result.Success<User>>(result)
        assertEquals("user-123", result.data.id)
        assertEquals(0, api.getCurrentUserCallCount) // Not called
    }

    @Test
    fun `getCurrentUser fetches from API on cache miss and caches result`() = runTest {
        val storage = FakeKeyValueStorage()
        val cache = UserProfileCache(storage = storage, cipher = FakeCrypto().cipher())
        // No cached user

        val api = FakeAuthApiClientForRepo(getCurrentUserResult = Result.Success(testUser))
        val (repo, _, _) = createRepo(apiClient = api, profileCache = cache)

        val result = repo.getCurrentUser()
        assertIs<Result.Success<User>>(result)
        assertEquals("user-123", result.data.id)
        assertEquals(1, api.getCurrentUserCallCount)

        // Verify it was cached
        val cached = cache.get()
        assertNotNull(cached)
        assertEquals("user-123", cached.id)
    }

    @Test
    fun `getCurrentUser falls back to stale cache on network error`() = runTest {
        val storage = FakeKeyValueStorage()
        val cache = UserProfileCache(storage = storage, cipher = FakeCrypto().cipher())
        cache.put(testUser)

        // Expire the cache by setting timestamp to 20 minutes ago
        val twentyMinAgo = kotlinx.datetime.Clock.System.now().toEpochMilliseconds() - (20 * 60 * 1000L)
        storage.putLong("cached_user_profile_at", twentyMinAgo)

        // Verify get() returns null (expired)
        assertNull(cache.get())

        // API returns error
        val api = FakeAuthApiClientForRepo(
            getCurrentUserResult = Result.Error(NetworkError.ConnectivityError())
        )
        val (repo, _, _) = createRepo(apiClient = api, profileCache = cache)

        // Should fall back to stale cache
        val result = repo.getCurrentUser()
        assertIs<Result.Success<User>>(result)
        assertEquals("user-123", result.data.id)
    }

    @Test
    fun `getCurrentUser returns error when no cache and API fails`() = runTest {
        val api = FakeAuthApiClientForRepo(
            getCurrentUserResult = Result.Error(NetworkError.ConnectivityError())
        )
        val storage = FakeKeyValueStorage()
        val cache = UserProfileCache(storage = storage, cipher = FakeCrypto().cipher())
        val (repo, _, _) = createRepo(apiClient = api, profileCache = cache)

        val result = repo.getCurrentUser()
        assertIs<Result.Error>(result)
        assertIs<NetworkError.ConnectivityError>(result.error)
    }

    @Test
    fun `getCurrentUser works without profile cache`() = runTest {
        val api = FakeAuthApiClientForRepo(getCurrentUserResult = Result.Success(testUser))
        val (repo, _, _) = createRepo(apiClient = api, profileCache = null)

        val result = repo.getCurrentUser()
        assertIs<Result.Success<User>>(result)
        assertEquals("user-123", result.data.id)
    }

    // ========================
    // isAuthenticated
    // ========================

    @Test
    fun `isAuthenticated returns false when no token`() = runTest {
        val (repo, _, _) = createRepo()
        assertFalse(repo.isAuthenticated())
    }

    @Test
    fun `isAuthenticated returns true when token is valid`() = runTest {
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken }
        val (repo, _, _) = createRepo(tokenStorage = tokenStorage)
        assertTrue(repo.isAuthenticated())
    }

    @Test
    fun `isAuthenticated stays true when only the access token has expired`() = runTest {
        val tokenStorage = FakeTokenStorage().apply { storedToken = testToken.copy(issuedAt = 0) }
        val (repo, _, _) = createRepo(tokenStorage = tokenStorage)
        assertTrue(repo.isAuthenticated())
    }

    // ========================
    // register / verifyEmail (delegation tests)
    // ========================

    @Test
    fun `register delegates to API client`() = runTest {
        val registerResult = RegisterResult(
            email = "new@example.com",
            message = "Check your inbox"
        )
        val api = FakeAuthApiClientForRepo(registerResult = Result.Success(registerResult))
        val (repo, _, _) = createRepo(apiClient = api)

        val result = repo.register("new@example.com", "Pass123@", "Pass123@")
        assertIs<Result.Success<RegisterResult>>(result)
        assertEquals(registerResult, result.data)
    }

    @Test
    fun `verifyEmail delegates to API client`() = runTest {
        val verifyResult = VerifyEmailResult(emailVerified = true)
        val api = FakeAuthApiClientForRepo(verifyEmailResult = Result.Success(verifyResult))
        val (repo, _, _) = createRepo(apiClient = api)

        val result = repo.verifyEmail("test@example.com", "123456")
        assertIs<Result.Success<VerifyEmailResult>>(result)
        assertTrue(result.data.emailVerified)
    }
}

/**
 * Fake [AuthApi] for repository testing.
 *
 * Implements the [AuthApi] interface with configurable results,
 * allowing [AuthRepositoryImpl] to be tested without Ktor/HTTP.
 */
class FakeAuthApiClientForRepo(
    var loginResult: Result<LoginResult> = Result.Success(
        LoginResult.SignedIn(AuthToken("test-access", "test-refresh", 3600))
    ),
    var registerResult: Result<RegisterResult> = Result.Success(
        RegisterResult("test@example.com", "Check your inbox")
    ),
    var verifyEmailResult: Result<VerifyEmailResult> = Result.Success(
        VerifyEmailResult(true)
    ),
    var refreshResult: Result<AuthToken> = Result.Success(
        AuthToken("refreshed-access", "refreshed-refresh", 3600)
    ),
    var getCurrentUserResult: Result<User> = Result.Error(NetworkError.Unauthorized()),
    var logoutThrows: Boolean = false
) : AuthApi {
    var getCurrentUserCallCount = 0
    var loggedOutRefreshToken: String? = null
    var loggedOutEverywhere: Boolean? = null
    var logoutResult: Result<Unit> = Result.Success(Unit)

    override suspend fun login(email: String, password: String): Result<LoginResult> = loginResult

    var mfaResult: Result<AuthToken> = Result.Success(AuthToken("mfa-access", "mfa-refresh", 3600))

    override suspend fun completeMfaLogin(mfaToken: String, factor: SecondFactor): Result<AuthToken> = mfaResult

    override suspend fun startTwoFactorEnrolment(mfaToken: String): Result<TwoFactorSetup> =
        Result.Success(TwoFactorSetup("SECRETKEY", "otpauth://totp/x"))

    override suspend fun confirmTwoFactorEnrolment(mfaToken: String, code: String): Result<EnrolledSignIn> =
        mfaResult.map { EnrolledSignIn(it, listOf("a1", "b2")) }

    override suspend fun register(email: String, password: String, confirmPassword: String): Result<RegisterResult> = registerResult

    override suspend fun verifyEmail(email: String, verificationToken: String): Result<VerifyEmailResult> = verifyEmailResult

    override suspend fun resendVerification(email: String): Result<Unit> = Result.Success(Unit)

    override suspend fun refreshToken(refreshToken: String): Result<AuthToken> = refreshResult

    override suspend fun getCurrentUser(): Result<User> {
        getCurrentUserCallCount++
        return getCurrentUserResult
    }

    override suspend fun logout(refreshToken: String, everywhere: Boolean): Result<Unit> {
        if (logoutThrows) throw RuntimeException("Network error")
        loggedOutRefreshToken = refreshToken
        loggedOutEverywhere = everywhere
        return logoutResult
    }

    var changedPasswordWith: String? = null

    override suspend fun changePassword(
        refreshToken: String,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
    ): Result<Unit> {
        changedPasswordWith = refreshToken
        return Result.Success(Unit)
    }

    override suspend fun requestPasswordReset(email: String): Result<Unit> = Result.Success(Unit)

    override suspend fun resetPassword(email: String, token: String, newPassword: String, confirmPassword: String): Result<Unit> = Result.Success(Unit)
}
