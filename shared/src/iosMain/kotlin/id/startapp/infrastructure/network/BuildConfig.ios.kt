package id.startapp.infrastructure.network

import platform.Foundation.NSBundle
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform

/**
 * iOS implementation of BuildConfig.
 *
 * Values come from the app's Info.plist. API_BASE_URL is filled in from the build
 * configuration files under ios/Configuration.
 */
@OptIn(ExperimentalNativeApi::class)
actual object BuildConfig {
    // Declared before API_BASE_URL, which depends on it: properties initialise in order.
    actual val IS_DEBUG: Boolean = readPlistBoolean("IS_DEBUG") ?: Platform.isDebugBinary

    actual val API_BASE_URL: String = resolveApiBaseUrl(readPlistString("API_BASE_URL"), IS_DEBUG)

    actual val VERSION_NAME: String = readPlistString("CFBundleShortVersionString") ?: "1.0.0"

    actual val VERSION_CODE: Int = readPlistString("CFBundleVersion")?.toIntOrNull() ?: 1

    // Default timeout values (can be overridden via Info.plist)
    actual val REQUEST_TIMEOUT_MS: Long = readPlistString("REQUEST_TIMEOUT_MS")?.toLongOrNull() ?: 30000L

    actual val CONNECT_TIMEOUT_MS: Long = readPlistString("CONNECT_TIMEOUT_MS")?.toLongOrNull() ?: 10000L

    actual val SOCKET_TIMEOUT_MS: Long = readPlistString("SOCKET_TIMEOUT_MS")?.toLongOrNull() ?: 30000L

    private fun readPlistString(key: String): String? {
        return NSBundle.mainBundle.objectForInfoDictionaryKey(key) as? String
    }

    private fun readPlistBoolean(key: String): Boolean? {
        return NSBundle.mainBundle.objectForInfoDictionaryKey(key) as? Boolean
    }
}

/** Only debug builds have a default address: a release build must be told where its server is. */
internal fun resolveApiBaseUrl(configured: String?, isDebug: Boolean): String {
    if (!configured.isNullOrBlank()) return configured
    check(isDebug) { "API_BASE_URL is not set. A release build needs it in the app's Info.plist." }
    return "http://localhost:3000"
}
