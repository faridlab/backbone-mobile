package id.startapp.infrastructure.database.dao

import id.startapp.infrastructure.crypto.RecordCipher
import id.startapp.infrastructure.database.DatabaseManager
import kotlinx.datetime.Clock

/**
 * Data Access Object for the entity_cache table.
 *
 * Provides a generic JSON blob cache with TTL support
 * for offline-first data access. The JSON is encrypted; an entry that cannot be decrypted
 * counts as a cache miss, because it can be fetched again.
 */
class CacheDao(private val cipher: RecordCipher) {

    private val queries get() = DatabaseManager.getDatabase().cacheQueriesQueries

    /**
     * Get cached JSON if not expired. Returns null on cache miss.
     */
    fun getIfValid(key: String): String? {
        val now = Clock.System.now().toEpochMilliseconds()
        return queries.selectIfValid(key, now).executeAsOneOrNull()?.let(cipher::open)
    }

    /**
     * Get cached JSON regardless of expiry (offline fallback).
     * Returns null if the key has never been cached.
     */
    fun getAny(key: String): CacheEntry? {
        val row = queries.selectAny(key).executeAsOneOrNull() ?: return null
        return CacheEntry(
            jsonData = cipher.open(row.json_data) ?: return null,
            cachedAt = row.cached_at,
            expiresAt = row.expires_at
        )
    }

    /**
     * Store or update a cache entry. Throws, and stores nothing, when it cannot be encrypted.
     *
     * @param key Unique cache key
     * @param jsonData Serialized JSON string
     * @param ttlMs Time-to-live in milliseconds
     */
    fun put(key: String, jsonData: String, ttlMs: Long) {
        val now = Clock.System.now().toEpochMilliseconds()
        queries.upsertCache(
            cache_key = key,
            json_data = cipher.seal(jsonData),
            cached_at = now,
            expires_at = now + ttlMs
        )
    }

    /**
     * Remove a specific cache entry.
     */
    fun remove(key: String) {
        queries.deleteByKey(key)
    }

    /**
     * Remove all entries whose key starts with [prefix].
     * Useful for invalidating parameterized list caches (e.g. "orders:list:*").
     */
    fun removeByPrefix(prefix: String) {
        queries.deleteByKeyPrefix("$prefix%")
    }

    /**
     * Remove all expired entries.
     */
    fun cleanup() {
        val now = Clock.System.now().toEpochMilliseconds()
        queries.deleteExpired(now)
    }

    /**
     * Clear all cache entries (e.g., on logout).
     */
    fun clearAll() {
        queries.deleteAll()
    }
}

/**
 * Cache entry with metadata for staleness checks.
 */
data class CacheEntry(
    val jsonData: String,
    val cachedAt: Long,
    val expiresAt: Long
) {
    val isExpired: Boolean
        get() = Clock.System.now().toEpochMilliseconds() > expiresAt
}
