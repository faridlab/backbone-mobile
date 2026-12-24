package id.startapp.infrastructure.repository

import id.startapp.core.api.BaseCrudApiClient
import id.startapp.domain.types.Result
import id.startapp.infrastructure.cache.CacheTTL
import id.startapp.infrastructure.database.dao.CacheDao
import id.startapp.infrastructure.network.ConnectivityMonitor
import id.startapp.infrastructure.pagination.PaginatedApiResponse
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer
import kotlin.time.Duration

/** The two writes of an API client that need the entity's concrete type. */
class ApiWrites<E>(
    val create: suspend (E, idempotencyKey: String?) -> Result<E>,
    val update: suspend (String, E) -> Result<E>,
)

/**
 * The offline-first repository of any entity that has a [BaseCrudApiClient] and a serializer, so a
 * generated entity needs no repository written by hand. Build one with [toRepository].
 */
class ApiRepository<E>(
    private val api: BaseCrudApiClient<E>,
    private val serializer: KSerializer<E>,
    private val writes: ApiWrites<E>,
    entityType: String,
    cacheDao: CacheDao,
    connectivityMonitor: ConnectivityMonitor,
    ttl: Duration = CacheTTL.DEFAULT,
) : OfflineFirstRepository<E>(entityType, ttl, cacheDao, connectivityMonitor) {

    override suspend fun fetchOneFromApi(id: String) = api.getById(id)

    override suspend fun fetchListFromApi(page: Int, limit: Int, sortBy: String, sortDesc: Boolean) =
        api.getAll(page, limit, sortBy, sortDesc)

    override suspend fun fetchFilteredListFromApi(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
        filters: Map<String, String>,
    ) = api.getAll(page, limit, sortBy, sortDesc, filters)

    override suspend fun createInApi(entity: E, idempotencyKey: String?) = writes.create(entity, idempotencyKey)

    override suspend fun updateInApi(id: String, entity: E) = writes.update(id, entity)

    override suspend fun deleteFromApi(id: String) = api.delete(id)

    override fun serializeOne(item: E) = json.encodeToString(serializer, item)

    override fun deserializeOne(jsonStr: String) = json.decodeFromString(serializer, jsonStr)

    override fun serializeList(response: PaginatedApiResponse<E>) =
        json.encodeToString(PaginatedApiResponse.serializer(serializer), response)

    override fun deserializeList(jsonStr: String) =
        json.decodeFromString(PaginatedApiResponse.serializer(serializer), jsonStr)
}

/** A repository over this client that sends the entity itself as the body of a write. */
inline fun <reified E : Any> BaseCrudApiClient<E>.toRepository(
    entityType: String,
    cacheDao: CacheDao,
    connectivityMonitor: ConnectivityMonitor,
    ttl: Duration = CacheTTL.DEFAULT,
): ApiRepository<E> = ApiRepository(
    api = this,
    serializer = serializer<E>(),
    writes = ApiWrites(
        create = { entity, idempotencyKey -> create(entity, idempotencyKey) },
        update = { id, entity -> update(id, entity) },
    ),
    entityType = entityType,
    cacheDao = cacheDao,
    connectivityMonitor = connectivityMonitor,
    ttl = ttl,
)
