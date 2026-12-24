package id.startapp.infrastructure.repository

import id.startapp.core.api.BaseCrudApiClient
import id.startapp.core.usecase.CrudRepository
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.database.dao.CacheDao
import id.startapp.infrastructure.database.dao.CacheEntry
import id.startapp.infrastructure.pagination.PaginatedApiResponse
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.statement.HttpResponse
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * Runs on the JVM only: the cache and the connectivity monitor are concrete platform-bound classes,
 * and the mocking library that can replace them is not available in common code.
 */
class OfflineFirstRepositoryCrudTest {

    @Serializable
    private data class Item(val id: String, val name: String)

    private val cache = mutableMapOf<String, String>()
    private val cacheDao = mockk<CacheDao> {
        every { getIfValid(any()) } answers { cache[firstArg()] }
        every { getAny(any()) } answers { cache[firstArg<String>()]?.let { CacheEntry(it, 0, Long.MAX_VALUE) } }
        every { put(any(), any(), any()) } answers { cache[firstArg()] = secondArg<String>() }
        every { remove(any()) } answers { cache.remove(firstArg<String>()) }
        every { removeByPrefix(any()) } answers { cache.keys.removeAll { it.startsWith(firstArg<String>()) } }
    }

    private val calls = mutableListOf<String>()
    private var offline = false

    private fun <R> respond(call: String, value: R): Result<R> {
        calls += call
        return if (offline) Result.Error(NetworkError.ConnectivityError()) else Result.Success(value)
    }

    private fun page(vararg items: Item) =
        PaginatedApiResponse(items.toList(), items.size, 1, 20, 1, hasNext = false, hasPrev = false)

    /** What the generator emits today: reads and delete only. */
    private open inner class ReadOnlyRepository : OfflineFirstRepository<Item>(
        entityType = "items",
        ttl = 5.minutes,
        cacheDao = cacheDao,
        connectivityMonitor = mockk(),
    ) {
        override suspend fun fetchOneFromApi(id: String) = respond("one", Item(id, "server"))
        override suspend fun fetchListFromApi(page: Int, limit: Int, sortBy: String, sortDesc: Boolean) =
            respond("list", page(Item("1", "server")))
        override fun serializeOne(item: Item): String = json.encodeToString(item)
        override fun deserializeOne(jsonStr: String): Item = json.decodeFromString(jsonStr)
        override fun serializeList(response: PaginatedApiResponse<Item>): String = json.encodeToString(response)
        override fun deserializeList(jsonStr: String): PaginatedApiResponse<Item> = json.decodeFromString(jsonStr)
    }

    private inner class WritableRepository : ReadOnlyRepository() {
        override suspend fun createInApi(entity: Item, idempotencyKey: String?) =
            respond("create", entity.copy(id = "9"))
        override suspend fun updateInApi(id: String, entity: Item) = respond("update", entity)
        override suspend fun fetchFilteredListFromApi(
            page: Int,
            limit: Int,
            sortBy: String,
            sortDesc: Boolean,
            filters: Map<String, String>,
        ) = respond("list$filters", page(Item("2", filters.toString())))
    }

    private val repository: CrudRepository<Item> = WritableRepository()

    private suspend fun CrudRepository<Item>.list(filters: Map<String, String> = emptyMap()) =
        findAll(1, 20, "created_at", true, filters)

    @Test
    fun `create returns the server entity and the next list read asks the server`() = runTest {
        repository.list()
        assertEquals(Result.Success(Item("9", "new")), repository.create(Item("", "new")))
        repository.list()
        assertEquals(listOf("list", "create", "list"), calls)
    }

    private class ItemApi(http: HttpClient) : BaseCrudApiClient<Item>(http, "http://localhost") {
        override val basePath = "$baseUrl/items"
        override suspend fun deserializeOne(response: HttpResponse) = Item("9", "new")
        override suspend fun deserializeList(response: HttpResponse) = error("not used")
    }

    @Test
    fun `a create through an api client carries the key it was given`() = runTest {
        val keys = mutableListOf<String?>()
        val engine = MockEngine { request ->
            keys += request.headers["Idempotency-Key"]
            respond("")
        }
        val api = ItemApi(HttpClient(engine) { install(HttpTimeout) })

        val created = api.toRepository("items", cacheDao, mockk()).create(Item("", "new"), "key-1")

        assertEquals(Result.Success(Item("9", "new")), created)
        assertEquals(listOf<String?>("key-1"), keys)
    }

    @Test
    fun `update caches the returned record and drops the lists`() = runTest {
        repository.findById("1")
        repository.list()
        repository.update("1", Item("1", "edited"))

        assertEquals(Result.Success(Item("1", "edited")), repository.findById("1"))
        repository.list()
        assertEquals(listOf("one", "list", "update", "list"), calls)
    }

    @Test
    fun `a failed write keeps the cache`() = runTest {
        repository.list()
        offline = true
        assertIs<Result.Error>(repository.create(Item("", "new")))
        assertIs<Result.Success<*>>(repository.list())
        assertEquals(listOf("list", "create"), calls)
    }

    @Test
    fun `each filter set has its own cached page`() = runTest {
        val open = mapOf("status" to "open", "name[contain]" to "a")
        val unfiltered = repository.list()
        val filtered = repository.list(open)
        assertTrue(unfiltered != filtered)

        assertEquals(filtered, repository.list(mapOf("name[contain]" to "a", "status" to "open")))
        repository.list(mapOf("status" to "done"))
        assertEquals(listOf("list", "list$open", "list{status=done}"), calls)
    }

    @Test
    fun `fresh reads ask the server past a valid cache`() = runTest {
        repository.list()
        repository.findById("1")
        repository.findAllFresh(1, 20, "created_at", true, emptyMap())
        repository.findFreshById("1")
        assertEquals(listOf("list", "one", "list", "one"), calls)
    }

    @Test
    fun `a fresh list drops the other cached pages`() = runTest {
        repository.findAll(2, 20, "created_at", true, emptyMap())
        repository.findAllFresh(1, 20, "created_at", true, emptyMap())
        repository.findAll(2, 20, "created_at", true, emptyMap())
        assertEquals(listOf("list", "list", "list"), calls)
    }

    @Test
    fun `a failed fresh list is an error and leaves the cache for later reads`() = runTest {
        repository.list()
        offline = true
        assertIs<Result.Error>(repository.findAllFresh(1, 20, "created_at", true, emptyMap()))
        assertIs<Result.Success<*>>(repository.list())
        assertEquals(listOf("list", "list"), calls)
    }

    @Test
    fun `operations the subclass does not provide are errors`() = runTest {
        val readOnly: CrudRepository<Item> = ReadOnlyRepository()
        assertIs<Result.Error>(readOnly.create(Item("", "new")))
        assertIs<Result.Error>(readOnly.update("1", Item("1", "edited")))
        assertIs<Result.Error>(readOnly.list(mapOf("status" to "open")))
        assertTrue(calls.isEmpty())
    }
}
