package id.startapp.infrastructure.cache

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * How long cached records stay fresh.
 *
 * A repository takes [DEFAULT] unless it is given another duration. An app declares the durations of its
 * own record types next to their repositories: short for records that change often, long for reference
 * data that rarely does.
 */
object CacheTTL {
    val NOTIFICATIONS: Duration = 4.hours
    val SETTINGS: Duration = 30.days

    // Default for unlisted entities
    val DEFAULT: Duration = 30.minutes
}

/** Convert a [Duration] to milliseconds for [CacheDao.put]. */
val Duration.inWholeMillisecondsLong: Long get() = inWholeMilliseconds
