package id.startapp.infrastructure.repository

import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.database.dao.CacheDao
import id.startapp.infrastructure.pagination.PaginatedApiResponse
import id.startapp.infrastructure.sync.SyncTestBed
import id.startapp.infrastructure.sync.createOnlineConnectivityMonitor
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/** Tests the list a screen ends up with when the repository has no delta fetch. */
class OfflineFirstRepositoryTest {

    private val bed = SyncTestBed()

    @AfterTest
    fun tearDown() = bed.close()

    @Test
    fun `an expired list is fetched again`() = runTest {
        val repo = NoteRepository(bed.cacheDao, ttl = EXPIRED)
        repo.cacheTitle("old")

        assertEquals("new", repo.observedTitle())
        assertEquals(1, repo.fetchCount)
    }

    @Test
    fun `an expired list is served when the fetch fails`() = runTest {
        val repo = NoteRepository(bed.cacheDao, ttl = EXPIRED)
        repo.cacheTitle("old")
        repo.online = false

        assertEquals("old", repo.observedTitle())
        assertEquals(1, repo.fetchCount)
    }

    @Test
    fun `a list that has not expired is served without a fetch`() = runTest {
        val repo = NoteRepository(bed.cacheDao, ttl = 1.hours)
        repo.cacheTitle("old")

        assertEquals("old", repo.observedTitle())
        assertEquals(0, repo.fetchCount)
    }

    private companion object {
        val EXPIRED = (-1).hours
    }
}

@Serializable
private data class Note(val id: String, val title: String, val updatedAt: String)

private class NoteRepository(cacheDao: CacheDao, ttl: Duration) :
    OfflineFirstRepository<Note>("notes", ttl, cacheDao, createOnlineConnectivityMonitor()) {

    var online = true
    var fetchCount = 0

    fun cacheTitle(title: String) = cacheList(1, 20, "created_at", true, pageOf(title))

    suspend fun observedTitle(): String =
        assertIs<Result.Success<PaginatedApiResponse<Note>>>(observeAll().last().result).data.data.single().title

    override suspend fun fetchOneFromApi(id: String): Result<Note> = error("not used")

    override suspend fun fetchListFromApi(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
    ): Result<PaginatedApiResponse<Note>> {
        fetchCount++
        return if (online) Result.Success(pageOf("new")) else Result.Error(NetworkError.ConnectivityError())
    }

    override fun serializeOne(item: Note): String = Json.encodeToString(item)
    override fun deserializeOne(jsonStr: String): Note = Json.decodeFromString(jsonStr)
    override fun serializeList(response: PaginatedApiResponse<Note>): String = Json.encodeToString(response)
    override fun deserializeList(jsonStr: String): PaginatedApiResponse<Note> = Json.decodeFromString(jsonStr)

    private fun pageOf(title: String) = PaginatedApiResponse(
        data = listOf(Note("1", title, "2026-01-01T00:00:00Z")),
        total = 1,
        page = 1,
        limit = 20,
        totalPages = 1,
        hasNext = false,
        hasPrev = false,
    )
}
