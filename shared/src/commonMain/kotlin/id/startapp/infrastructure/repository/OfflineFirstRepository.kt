package id.startapp.infrastructure.repository

import id.startapp.core.logging.AppLogger
import id.startapp.core.usecase.CrudRepository
import id.startapp.domain.types.Result
import id.startapp.domain.types.NetworkError
import id.startapp.infrastructure.cache.inWholeMillisecondsLong
import id.startapp.infrastructure.database.dao.CacheDao
import id.startapp.infrastructure.network.ConnectivityMonitor
import id.startapp.infrastructure.network.ConnectivityStatus
import id.startapp.infrastructure.pagination.PaginatedApiResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Duration

/**
 * Stale-while-revalidate read result.
 *
 * Emitted by [OfflineFirstRepository.observeAll] / `observeAllFiltered` so
 * screens can render the cached snapshot immediately (`isRevalidating = true`)
 * and then update when fresh data arrives (`isRevalidating = false`).
 *
 * Typical UI pattern:
 * ```
 * LinearProgressIndicator(
 *     modifier = Modifier.fillMaxWidth().alpha(if (read.isRevalidating) 1f else 0f)
 * )
 * ```
 *
 * @property result the cache snapshot or the freshly-validated result
 * @property isRevalidating true on the leading cached emission while the
 *   server is being asked for changes; false on the final emission
 */
data class CacheRead<T>(
    val result: Result<T>,
    val isRevalidating: Boolean,
)

/**
 * Abstract cache-first repository for offline-first data access with
 * stale-while-revalidate (SWR) reads.
 *
 * Read strategy:
 * 1. Return valid cache immediately if available
 * 2. Fetch from network on cache miss or expiry
 * 3. Fall back to stale cache if network fails (offline support)
 * 4. Cache network responses for future use
 *
 * For lists, [observeAll] / `observeAllFiltered` render the cached snapshot
 * instantly and revalidate in the background; when the backend exposes an
 * `updated_at[gte]` filter, override [fetchListSinceFromApi] for true delta
 * sync instead of stale-until-TTL behaviour.
 *
 * Subclasses provide:
 * - [entityType] for cache key namespacing
 * - [ttl] for cache expiry duration
 * - [fetchOneFromApi] / [fetchListFromApi] for network calls
 * - [serializeOne] / [deserializeOne] / [serializeList] / [deserializeList] for JSON
 */
abstract class OfflineFirstRepository<T>(
    protected val entityType: String,
    protected val ttl: Duration,
    protected val cacheDao: CacheDao,
    protected val connectivityMonitor: ConnectivityMonitor,
    protected val json: Json = Json { ignoreUnknownKeys = true },
) : CrudRepository<T> {
    private val logger = AppLogger.withTag("OfflineRepo:$entityType")

    // -- Template methods for subclasses --

    protected abstract suspend fun fetchOneFromApi(id: String): Result<T>

    protected abstract suspend fun fetchListFromApi(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
    ): Result<PaginatedApiResponse<T>>

    /**
     * Optional delta fetch — return only records updated since [updatedSince].
     *
     * Subclasses opt in by overriding this and calling their API client's
     * `updatedSince` parameter. Default returns `null`, signalling that delta-sync
     * isn't supported for this entity (the base class falls back to plain
     * cache-with-TTL behaviour).
     *
     * The expected timestamp format is whatever the backend accepts for
     * `updated_at[gte]` (typically ISO-8601, e.g. `2026-05-02T10:30:00Z`).
     */
    protected open suspend fun fetchListSinceFromApi(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
        updatedSince: String,
    ): Result<PaginatedApiResponse<T>>? = null

    /**
     * Optional delete extension point. Default returns `null`, meaning the
     * subclass hasn't opted in to cache-aware delete. Override to plug in the
     * appropriate API call:
     *
     * ```kotlin
     * override suspend fun deleteFromApi(id: String) = todoApi.delete(id)
     * ```
     */
    protected open suspend fun deleteFromApi(id: String): Result<Unit>? = null

    /** Optional create extension point, e.g. `= api.create(entity, idempotencyKey)`. `null` means unsupported. */
    protected open suspend fun createInApi(entity: T, idempotencyKey: String?): Result<T>? = null

    /** Optional update extension point, e.g. `= api.update(id, entity)`. `null` means unsupported. */
    protected open suspend fun updateInApi(id: String, entity: T): Result<T>? = null

    /**
     * Optional filtered list extension point, e.g.
     * `= api.getAll(page, limit, sortBy, sortDesc, filters)`. `null` means unsupported: [findAll]
     * then reports an error rather than returning rows the filters should have left out.
     */
    protected open suspend fun fetchFilteredListFromApi(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
        filters: Map<String, String>,
    ): Result<PaginatedApiResponse<T>>? = null

    protected abstract fun serializeOne(item: T): String
    protected abstract fun deserializeOne(jsonStr: String): T
    protected abstract fun serializeList(response: PaginatedApiResponse<T>): String
    protected abstract fun deserializeList(jsonStr: String): PaginatedApiResponse<T>

    // -- Cache-first read operations --

    /**
     * Get a single entity by ID with cache-first strategy.
     */
    suspend fun getById(id: String): Result<T> {
        val cacheKey = itemCacheKey(id)

        // 1. Check valid cache
        val cached = cacheDao.getIfValid(cacheKey)
        if (cached != null) {
            return try {
                Result.Success(deserializeOne(cached))
            } catch (_: Exception) {
                cacheDao.remove(cacheKey)
                fetchByIdAndCache(cacheKey, id)
            }
        }

        // 2. Fetch from network (or fall back to stale cache)
        return fetchByIdAndCache(cacheKey, id)
    }

    /**
     * Get paginated list — offline-first with delta-sync.
     *
     * Read order:
     * 1. If we have any cached snapshot, derive its newest `updated_at`/`updatedAt`
     *    timestamp and ask the server for records changed since that point only
     *    (cheap query). Empty delta → cache is fresh, return it. Non-empty →
     *    merge new/updated records into the cache by `id` and return the merged
     *    list. If the network call fails, return the cached snapshot (offline).
     * 2. If no cache exists, do a full fetch and cache the result.
     * 3. If the cache has no extractable timestamp (older snapshot or entity
     *    without `updated_at`) we treat it as opaque — return it if still within
     *    TTL, otherwise full-refetch. This matches the legacy behavior for
     *    repos that haven't opted into [fetchListSinceFromApi].
     *
     * For correctness on **deletes**, callers should invoke [invalidateLists]
     * after a successful delete — server-side deletions don't surface in
     * `updated_at[gte]` queries, so the cached row would otherwise linger.
     */
    suspend fun getAll(
        page: Int = 1,
        limit: Int = 20,
        sortBy: String = "created_at",
        sortDesc: Boolean = true,
    ): Result<PaginatedApiResponse<T>> {
        val cacheKey = listCacheKey(page, limit, sortBy, sortDesc)
        return readWithDelta(
            cacheKey = cacheKey,
            fullFetch = { fetchListAndCache(cacheKey, page, limit, sortBy, sortDesc) },
            deltaFetch = { since -> fetchListSinceFromApi(page, limit, sortBy, sortDesc, since) },
        )
    }

    /**
     * Stale-while-revalidate observe — instant cache + background revalidate.
     *
     * Returns a cold [Flow] that emits up to twice:
     * 1. The cached snapshot (if any) with `isRevalidating = true` — screens
     *    render this immediately so the list appears with no network wait.
     * 2. The validated/merged result with `isRevalidating = false` — screens
     *    update if anything changed; if nothing changed, Compose's structural
     *    equality skips the recomposition automatically.
     *
     * If there's no cache, only the second emission fires (after a full fetch).
     * If the network call fails, the second emission carries the error so the
     * UI can surface it (the cached data is still on screen from emission 1).
     */
    fun observeAll(
        page: Int = 1,
        limit: Int = 20,
        sortBy: String = "created_at",
        sortDesc: Boolean = true,
    ): Flow<CacheRead<PaginatedApiResponse<T>>> = observeWithCache(
        cacheKey = listCacheKey(page, limit, sortBy, sortDesc),
        fresh = { revalidateList(listCacheKey(page, limit, sortBy, sortDesc), page, limit, sortBy, sortDesc) },
    )

    /**
     * SWR "revalidate" leg used by [observeAll].
     *
     *  - Cache present + repo provides a delta override
     *      (`fetchListSinceFromApi`) → ask the server only for items modified
     *      since `max(metadata.updated_at)` in cache. Merge into the existing
     *      snapshot. Compose deduplicates the emission if nothing changed.
     *  - Cache present + no delta override → return cached as-is, no
     *      network call, while it is younger than [ttl]. Once expired, do a
     *      full fetch and return the cache only if that fetch fails.
     *  - Empty cache → must full-fetch; the screen has nothing else to show.
     *
     * Critical: this method does NOT fall back to `fetchListAndCache` on every
     * call. That would re-fetch the whole page each time the screen opens,
     * replacing the cache wholesale and causing visible flicker.
     */
    protected suspend fun revalidateList(
        cacheKey: String,
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
    ): Result<PaginatedApiResponse<T>> = withContext(Dispatchers.Default) {
        revalidateListImpl(cacheKey, page, limit, sortBy, sortDesc)
    }

    private suspend fun revalidateListImpl(
        cacheKey: String,
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
    ): Result<PaginatedApiResponse<T>> {
        val cached = cacheDao.getAny(cacheKey)?.jsonData
        if (cached == null || isCachedListEmpty(cached)) {
            return fetchListAndCache(cacheKey, page, limit, sortBy, sortDesc)
        }

        val latestTs = extractLatestTimestamp(cached)
        if (latestTs != null) {
            val delta = fetchListSinceFromApi(page, limit, sortBy, sortDesc, latestTs)
            if (delta != null) {
                return when (delta) {
                    is Result.Success -> {
                        if (delta.data.data.isEmpty()) {
                            // Server says nothing changed — keep cache as-is.
                            // Refresh TTL so unrelated reads don't trigger a
                            // full fetch later.
                            try {
                                cacheDao.put(cacheKey, cached, ttl.inWholeMillisecondsLong)
                            } catch (_: Exception) {
                            }
                            try {
                                Result.Success(deserializeList(cached))
                            } catch (_: Exception) {
                                delta
                            }
                        } else {
                            val mergedJson = mergeListJson(cached, delta.data)
                            try {
                                cacheDao.put(cacheKey, mergedJson, ttl.inWholeMillisecondsLong)
                            } catch (_: Exception) {
                            }
                            try {
                                Result.Success(deserializeList(mergedJson))
                            } catch (_: Exception) {
                                Result.Success(delta.data)
                            }
                        }
                    }
                    is Result.Error -> {
                        // Network failed during delta — keep the cached snapshot
                        // on screen instead of surfacing an error, but log it so
                        // the failure isn't completely invisible.
                        logger.i { "delta revalidate failed (${delta.error}); serving cache" }
                        try {
                            Result.Success(deserializeList(cached))
                        } catch (_: Exception) {
                            delta
                        }
                    }
                }
            }
        }

        // No delta override available for this repo (or no timestamps in
        // cache), so nothing but the TTL says how old the data may be. Within it,
        // return cached as-is: a full-page re-fetch would cause flicker on every
        // screen open. After it, the server has to be asked; fetchListAndCache
        // falls back to the cached list when that fails.
        if (cacheDao.getIfValid(cacheKey) == null) {
            return fetchListAndCache(cacheKey, page, limit, sortBy, sortDesc)
        }
        return try {
            Result.Success(deserializeList(cached))
        } catch (_: Exception) {
            fetchListAndCache(cacheKey, page, limit, sortBy, sortDesc)
        }
    }

    /**
     * SWR helper used by [observeAll] and the parameterized `observeAllFiltered`
     * overrides in subclasses. Each subclass with its own filter shape calls
     * this with the right cache key + a closure that runs its existing
     * `getAllFiltered` (which already does cache + delta + merge).
     *
     * Emits cached first (if present and non-empty), then the fresh result.
     * Skipping the leading emission for empty caches avoids a flash of
     * "no items" before the network response arrives.
     */
    protected fun observeWithCache(
        cacheKey: String,
        fresh: suspend () -> Result<PaginatedApiResponse<T>>,
    ): Flow<CacheRead<PaginatedApiResponse<T>>> = flow {
        val cachedJson = cacheDao.getAny(cacheKey)?.jsonData
        if (cachedJson != null && !isCachedListEmpty(cachedJson)) {
            try {
                emit(CacheRead(Result.Success(deserializeList(cachedJson)), isRevalidating = true))
            } catch (_: Exception) {
                // malformed cache: silently fall through to the fresh fetch
            }
        }
        emit(CacheRead(fresh(), isRevalidating = false))
    }.flowOn(Dispatchers.Default) // SQLDelight reads + full-list JSON parse are
        // blocking/CPU — keep them off the collecting (Main) dispatcher.

    /**
     * Shared offline-first + delta-sync pipeline used by [getAll] and the
     * parameterized `getAllFiltered` overrides in subclasses.
     *
     * @param cacheKey full cache key (entity-type + filter) for the list snapshot
     * @param fullFetch fetches a fresh full page and writes it to the cache;
     *   used when there's no usable cache or the entity doesn't support delta
     * @param deltaFetch given the latest cached `updated_at`, returns only
     *   newer/updated records (or null when delta isn't supported for this filter)
     */
    protected suspend fun readWithDelta(
        cacheKey: String,
        fullFetch: suspend () -> Result<PaginatedApiResponse<T>>,
        deltaFetch: suspend (updatedSince: String) -> Result<PaginatedApiResponse<T>>?,
    ): Result<PaginatedApiResponse<T>> = withContext(Dispatchers.Default) {
        readWithDeltaImpl(cacheKey, fullFetch, deltaFetch)
    }

    private suspend fun readWithDeltaImpl(
        cacheKey: String,
        fullFetch: suspend () -> Result<PaginatedApiResponse<T>>,
        deltaFetch: suspend (updatedSince: String) -> Result<PaginatedApiResponse<T>>?,
    ): Result<PaginatedApiResponse<T>> {
        // 1. No cache at all → full fetch.
        val cached = cacheDao.getAny(cacheKey)?.jsonData
            ?: return fullFetch()

        // 2. Cache exists but it's an empty snapshot (no items yet). We can't
        // delta from "nothing", and serving an empty list back forever defeats
        // the purpose. Always full-refetch in this case so newly-created records
        // surface immediately.
        if (isCachedListEmpty(cached)) return fullFetch()

        val latestTs = extractLatestTimestamp(cached)
            // Cache present but timestamps not extractable: keep legacy
            // cache-with-TTL behavior — serve cache if not expired, otherwise
            // refetch.
            ?: return if (cacheDao.getIfValid(cacheKey) != null) {
                try { Result.Success(deserializeList(cached)) } catch (_: Exception) { fullFetch() }
            } else fullFetch()

        // 2. Try delta. If repo opted out → fall back to cache-with-TTL.
        val delta = deltaFetch(latestTs)
            ?: return if (cacheDao.getIfValid(cacheKey) != null) {
                try { Result.Success(deserializeList(cached)) } catch (_: Exception) { fullFetch() }
            } else fullFetch()

        return when (delta) {
            is Result.Success -> {
                if (delta.data.data.isEmpty()) {
                    // Server says: nothing changed since `latestTs`. Refresh the
                    // cache TTL so we don't keep round-tripping for the same key,
                    // and serve cached.
                    try {
                        cacheDao.put(cacheKey, cached, ttl.inWholeMillisecondsLong)
                    } catch (_: Exception) { }
                    try { Result.Success(deserializeList(cached)) } catch (_: Exception) { delta }
                } else {
                    // Merge by id (replace existing, prepend new). Keep paging
                    // metadata from the cached envelope; the delta envelope is
                    // small and reflects only the changed slice.
                    val mergedJson = mergeListJson(cached, delta.data)
                    try {
                        cacheDao.put(cacheKey, mergedJson, ttl.inWholeMillisecondsLong)
                    } catch (_: Exception) { }
                    try { Result.Success(deserializeList(mergedJson)) } catch (_: Exception) { Result.Success(delta.data) }
                }
            }
            is Result.Error -> {
                // Offline / server unreachable → serve cached snapshot.
                logger.i { "delta fetch failed (${delta.error}); serving cache" }
                try { Result.Success(deserializeList(cached)) } catch (_: Exception) { delta }
            }
        }
    }

    /** True when the cached list snapshot has no items (or the JSON is malformed). */
    private fun isCachedListEmpty(listJson: String): Boolean {
        return try {
            val items = Json.parseToJsonElement(listJson).jsonObject["data"]?.jsonArray
            items == null || items.isEmpty()
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Find the maximum `updated_at` / `updatedAt` value across the items in a
     * cached list response. Returns `null` if the JSON shape is unexpected or
     * none of the items expose a timestamp (in which case the caller falls back
     * to TTL-only caching). Works in JSON-space so it doesn't require
     * `T` to declare a timestamp property.
     */
    private fun extractLatestTimestamp(listJson: String): String? {
        return try {
            val root = Json.parseToJsonElement(listJson).jsonObject
            val items = root["data"]?.jsonArray ?: return null
            items.mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                // 1. Top-level `updatedAt` / `updated_at` (entities that store
                //    the timestamp directly).
                val top = obj["updatedAt"] ?: obj["updated_at"]
                (top as? JsonPrimitive)?.contentOrNull?.let { return@mapNotNull it }

                // 2. `metadata.updated_at` — the standard envelope layout. Without
                //    this branch, delta-sync silently falls back to TTL caching and
                //    stale list views can sit unrefreshed for hours after a write.
                val metadata = obj["metadata"] as? JsonObject ?: return@mapNotNull null
                val nested = metadata["updatedAt"] ?: metadata["updated_at"]
                (nested as? JsonPrimitive)?.contentOrNull
            }
                // Rank by parsed Instant, not lexicographically: raw-string max
                // sorts "…00Z" after "…00.5Z" and mixed offsets wrong, which can
                // pick a too-large "since" and silently drop newer rows from the
                // delta. Unparseable timestamps sort lowest; ties break on the
                // raw string. Returns the original string (the backend's format).
                .maxWithOrNull(
                    compareBy<String>(
                        { runCatching { Instant.parse(it) }.getOrNull() },
                        { it },
                    )
                )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Merge a delta response into a cached list snapshot at the JSON level so
     * we don't need to depend on the shape of `T`. Items in `delta.data` replace
     * cached items with the same `id`; items only present in `delta` are
     * prepended (newest first). Cached envelope fields (page/limit/total/etc.)
     * are preserved; `total` is bumped by the count of records that didn't exist
     * in the cache yet so paging stays roughly accurate.
     */
    private fun mergeListJson(
        cachedJson: String,
        delta: PaginatedApiResponse<T>,
    ): String {
        return try {
            val cachedRoot = Json.parseToJsonElement(cachedJson).jsonObject
            val cachedArr = cachedRoot["data"]?.jsonArray ?: JsonArray(emptyList())
            val deltaRoot = Json.parseToJsonElement(serializeList(delta)).jsonObject
            val deltaArr = deltaRoot["data"]?.jsonArray ?: JsonArray(emptyList())

            val deltaById: Map<String, kotlinx.serialization.json.JsonElement> =
                deltaArr.mapNotNull { el ->
                    val id = (el as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
                    if (id != null) id to el else null
                }.toMap()

            val cachedIds = cachedArr.mapNotNull {
                (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
            }.toSet()

            val replacedCached = cachedArr.map { item ->
                val id = (item as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
                if (id != null && deltaById.containsKey(id)) deltaById.getValue(id) else item
            }
            val newOnes = deltaArr.filter { el ->
                val id = (el as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
                id != null && id !in cachedIds
            }

            val mergedData = JsonArray(newOnes + replacedCached)
            val mergedRoot = JsonObject(
                cachedRoot.toMutableMap().apply {
                    put("data", mergedData)
                    val cachedTotal = cachedRoot["total"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    if (cachedTotal != null) {
                        put("total", JsonPrimitive(cachedTotal + newOnes.size))
                    }
                }
            )
            mergedRoot.toString()
        } catch (e: Exception) {
            // On any merge failure keep the existing cached snapshot intact.
            // Returning the delta envelope here would drop every unchanged cached
            // row (the delta is only the changed slice) — silent data loss.
            logger.e(e) { "list merge failed — keeping cached snapshot" }
            cachedJson
        }
    }

    /**
     * Force refresh from network, bypassing cache.
     */
    suspend fun refresh(
        page: Int = 1,
        limit: Int = 20,
        sortBy: String = "created_at",
        sortDesc: Boolean = true,
    ): Result<PaginatedApiResponse<T>> {
        val cacheKey = listCacheKey(page, limit, sortBy, sortDesc)
        cacheDao.remove(cacheKey)
        return fetchListAndCache(cacheKey, page, limit, sortBy, sortDesc)
    }

    /**
     * Force refresh a single entity by ID.
     */
    suspend fun refreshById(id: String): Result<T> {
        val cacheKey = itemCacheKey(id)
        cacheDao.remove(cacheKey)
        return fetchByIdAndCache(cacheKey, id)
    }

    /**
     * Delete an entity by id and keep the cache consistent.
     *
     * Calls the subclass-provided [deleteFromApi]. On success the matching
     * item cache and every list cache for this entity are dropped, so the
     * next read fetches a fresh list (delta-sync can't observe deletions
     * because the deleted record won't appear in `updated_at[gte]` results).
     *
     * If the subclass hasn't overridden [deleteFromApi] this returns
     * [NetworkError.UnknownError] without touching the network or cache.
     */
    override suspend fun delete(id: String): Result<Unit> {
        val result = deleteFromApi(id)
            ?: return Result.Error(NetworkError.UnknownError(
                IllegalStateException(
                    "delete() not supported for $entityType — override deleteFromApi"
                )
            ))
        if (result is Result.Success) {
            invalidateOne(id)
            invalidateLists()
        }
        return result
    }

    // -- CrudRepository: what the generated use cases, services and view models call --

    override suspend fun findById(id: String): Result<T> = getById(id)

    /**
     * A page of the list, cache-first. A filtered page has its own cache entry, kept until [ttl]
     * or the next write.
     */
    override suspend fun findAll(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
        filters: Map<String, String>,
    ): Result<PaginatedApiResponse<T>> {
        if (filters.isEmpty()) return getAll(page, limit, sortBy, sortDesc)
        val cacheKey = filteredListCacheKey(page, limit, sortBy, sortDesc, filters)
        return readWithDelta(
            cacheKey = cacheKey,
            fullFetch = {
                val fetched = fetchFilteredListFromApi(page, limit, sortBy, sortDesc, filters)
                    ?: unsupported("filtered findAll()", "fetchFilteredListFromApi")
                cacheOrServeStale(cacheKey, fetched)
            },
            deltaFetch = { null },
        )
    }

    /** The record from the server, never from the cache. Needs a connection. */
    override suspend fun findFreshById(id: String): Result<T> =
        fetchOneFromApi(id).also { if (it is Result.Success) cacheOne(id, it.data) }

    /**
     * A page from the server, never from the cache. On success every other cached page is dropped, as
     * it may be as old as the one just replaced. On failure the cache is left for offline reads.
     */
    override suspend fun findAllFresh(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
        filters: Map<String, String>,
    ): Result<PaginatedApiResponse<T>> = withContext(Dispatchers.Default) {
        val fetched = if (filters.isEmpty()) {
            fetchListFromApi(page, limit, sortBy, sortDesc)
        } else {
            fetchFilteredListFromApi(page, limit, sortBy, sortDesc, filters)
                ?: unsupported("filtered findAll()", "fetchFilteredListFromApi")
        }
        if (fetched is Result.Success) {
            invalidateLists()
            val cacheKey = if (filters.isEmpty()) {
                listCacheKey(page, limit, sortBy, sortDesc)
            } else {
                filteredListCacheKey(page, limit, sortBy, sortDesc, filters)
            }
            try {
                cacheDao.put(cacheKey, serializeList(fetched.data), ttl.inWholeMillisecondsLong)
            } catch (_: Exception) { }
        }
        fetched
    }

    /** Create on the server, then drop the cached lists. Needs a connection. */
    override suspend fun create(entity: T, idempotencyKey: String?): Result<T> {
        val result = createInApi(entity, idempotencyKey) ?: return unsupported("create()", "createInApi")
        if (result is Result.Success) invalidateLists()
        return result
    }

    /** Update on the server, cache the returned record and drop the cached lists. Needs a connection. */
    override suspend fun update(id: String, entity: T): Result<T> {
        val result = updateInApi(id, entity) ?: return unsupported("update()", "updateInApi")
        if (result is Result.Success) {
            invalidateLists()
            cacheOne(id, result.data)
        }
        return result
    }

    private fun unsupported(operation: String, hook: String): Result.Error =
        Result.Error(NetworkError.UnknownError(
            IllegalStateException("$operation not supported for $entityType — override $hook")
        ))

    private fun cacheOrServeStale(
        cacheKey: String,
        fetched: Result<PaginatedApiResponse<T>>,
    ): Result<PaginatedApiResponse<T>> {
        if (fetched is Result.Success) {
            try {
                cacheDao.put(cacheKey, serializeList(fetched.data), ttl.inWholeMillisecondsLong)
            } catch (_: Exception) { }
            return fetched
        }
        val stale = cacheDao.getAny(cacheKey) ?: return fetched
        return try { Result.Success(deserializeList(stale.jsonData)) } catch (_: Exception) { fetched }
    }

    /**
     * Run a write (typically `apiClient.create(...)` / `apiClient.update(...)`)
     * and keep the cache consistent on success.
     *
     * - Drops every `<entityType>:list:*` cache entry so the next list read
     *   refetches.
     * - If [cacheItem] is provided and the write returned an entity, that
     *   entity replaces the per-id cache. Pass `null` for writes that don't
     *   return the entity (e.g. an HTTP 204).
     *
     * Subclasses can use this to wrap their typed `create(req)` / `update(id, req)`
     * methods so callers don't have to remember to invalidate anything.
     */
    protected suspend fun <R : Any> writeAndInvalidate(
        write: suspend () -> Result<R>,
        cacheItem: ((R) -> Pair<String, T>)? = null,
    ): Result<R> {
        val result = write()
        if (result is Result.Success) {
            invalidateLists()
            if (cacheItem != null) {
                val (id, entity) = cacheItem(result.data)
                cacheOne(id, entity)
            }
        }
        return result
    }

    /**
     * Invalidate a single cached entity by ID.
     */
    fun invalidateOne(id: String) {
        try { cacheDao.remove(itemCacheKey(id)) } catch (_: Exception) { }
    }

    /**
     * Drop every cached `<entityType>:list:*` entry. Call after a write (create,
     * update, delete) so the next list read fetches fresh data instead of returning
     * a stale snapshot under the configured TTL.
     */
    fun invalidateLists() {
        try { cacheDao.removeByPrefix("$entityType:list:") } catch (_: Exception) { }
    }

    /**
     * Invalidate all cached data (items + lists) for this entity type.
     */
    fun invalidateAll() {
        try { cacheDao.removeByPrefix("$entityType:") } catch (_: Exception) { }
    }

    /**
     * Check if the current connectivity is offline.
     */
    fun isOffline(): Boolean {
        return connectivityMonitor.status.value == ConnectivityStatus.OFFLINE
    }

    /**
     * Cache a single entity directly (used by initial-sync warmups).
     */
    fun cacheOne(id: String, item: T) {
        try {
            cacheDao.put(itemCacheKey(id), serializeOne(item), ttl.inWholeMillisecondsLong)
        } catch (_: Exception) { }
    }

    /**
     * Cache a paginated list directly (used by initial-sync warmups).
     */
    fun cacheList(page: Int, limit: Int, sortBy: String, sortDesc: Boolean, response: PaginatedApiResponse<T>) {
        try {
            cacheDao.put(listCacheKey(page, limit, sortBy, sortDesc), serializeList(response), ttl.inWholeMillisecondsLong)
        } catch (_: Exception) { }
    }

    // -- Internal helpers --

    protected fun itemCacheKey(id: String): String = "$entityType:item:$id"

    protected fun listCacheKey(page: Int, limit: Int, sortBy: String, sortDesc: Boolean): String =
        "$entityType:list:$page:$limit:$sortBy:$sortDesc"

    // Sorted, so that the same filters given in another order share one entry. The JSON form
    // quotes names and values, so two different filter sets never share a key.
    private fun filteredListCacheKey(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
        filters: Map<String, String>,
    ): String {
        val sorted = filters.entries.sortedBy { it.key }.associate { it.key to JsonPrimitive(it.value) }
        return "${listCacheKey(page, limit, sortBy, sortDesc)}:${JsonObject(sorted)}"
    }

    private suspend fun fetchByIdAndCache(cacheKey: String, id: String): Result<T> {
        return when (val result = fetchOneFromApi(id)) {
            is Result.Success -> {
                try {
                    cacheDao.put(cacheKey, serializeOne(result.data), ttl.inWholeMillisecondsLong)
                } catch (_: Exception) { }
                result
            }
            is Result.Error -> {
                // Fall back to stale cache for offline support
                val stale = cacheDao.getAny(cacheKey)
                if (stale != null) {
                    try {
                        Result.Success(deserializeOne(stale.jsonData))
                    } catch (_: Exception) { result }
                } else {
                    result
                }
            }
        }
    }

    private suspend fun fetchListAndCache(
        cacheKey: String,
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
    ): Result<PaginatedApiResponse<T>> {
        return when (val result = fetchListFromApi(page, limit, sortBy, sortDesc)) {
            is Result.Success -> {
                try {
                    cacheDao.put(cacheKey, serializeList(result.data), ttl.inWholeMillisecondsLong)
                } catch (_: Exception) { }
                result
            }
            is Result.Error -> {
                val stale = cacheDao.getAny(cacheKey)
                if (stale != null) {
                    try {
                        Result.Success(deserializeList(stale.jsonData))
                    } catch (_: Exception) { result }
                } else {
                    result
                }
            }
        }
    }
}
