package id.startapp.infrastructure.di

import id.startapp.infrastructure.database.DatabaseManager
import id.startapp.infrastructure.database.createDriver
import id.startapp.infrastructure.network.ConnectivityMonitor
import id.startapp.infrastructure.storage.KeyValueStorage
import id.startapp.infrastructure.storage.Keychain
import id.startapp.infrastructure.storage.SecureStorage
import id.startapp.infrastructure.storage.SecureTokenStorage
import id.startapp.infrastructure.storage.TokenStorage
import org.koin.core.module.Module
import org.koin.dsl.module
import platform.Foundation.NSUserDefaults

/**
 * iOS-specific DI module.
 */
actual val platformModule: Module = module {
    // Platform-specific storage implementations
    single<SecureStorage> { IOSSecureStorage() }
    single<TokenStorage> { SecureTokenStorage(get()) }
    single<KeyValueStorage> { IOSKeyValueStorage() }

    // ConnectivityMonitor
    single { ConnectivityMonitor() }

    // Initialize database
    single {
        createDriver().also { driver ->
            DatabaseManager.initDriver(driver)
        }
    }
}

/**
 * iOS implementation of SecureStorage using the Keychain.
 */
class IOSSecureStorage : SecureStorage {

    override suspend fun storeAccessToken(token: String, lifetime: String) {
        Keychain.set(SecureStorage.KEY_ACCESS_TOKEN, token)
        Keychain.set(SecureStorage.KEY_ACCESS_TOKEN_LIFETIME, lifetime)
    }

    override suspend fun getAccessToken(): String? = Keychain.get(SecureStorage.KEY_ACCESS_TOKEN)
    override suspend fun getAccessTokenLifetime(): String? = Keychain.get(SecureStorage.KEY_ACCESS_TOKEN_LIFETIME)

    override suspend fun clearAccessToken() {
        Keychain.delete(SecureStorage.KEY_ACCESS_TOKEN)
        Keychain.delete(SecureStorage.KEY_ACCESS_TOKEN_LIFETIME)
    }

    override suspend fun storeRefreshToken(token: String) = Keychain.set(SecureStorage.KEY_REFRESH_TOKEN, token)
    override suspend fun getRefreshToken(): String? = Keychain.get(SecureStorage.KEY_REFRESH_TOKEN)
    override suspend fun clearRefreshToken() = Keychain.delete(SecureStorage.KEY_REFRESH_TOKEN)

    override suspend fun storeOAuthToken(provider: String, token: String) =
        Keychain.set("${SecureStorage.KEY_OAUTH_PREFIX}$provider", token)

    override suspend fun getOAuthToken(provider: String): String? =
        Keychain.get("${SecureStorage.KEY_OAUTH_PREFIX}$provider")

    override suspend fun clearOAuthTokens() {
        listOf("google", "github", "facebook", "apple").forEach { provider ->
            Keychain.delete("${SecureStorage.KEY_OAUTH_PREFIX}$provider")
        }
    }

    override suspend fun clearAll() {
        clearAccessToken()
        clearRefreshToken()
        clearOAuthTokens()
    }
}

/**
 * iOS implementation of KeyValueStorage using NSUserDefaults.
 *
 * This is for non-sensitive data like user preferences, settings, etc.
 * For sensitive data, use SecureStorage with Keychain.
 */
class IOSKeyValueStorage : KeyValueStorage {

    private val userDefaults = NSUserDefaults.standardUserDefaults

    override suspend fun putString(key: String, value: String?) {
        if (value != null) {
            userDefaults.setObject(value, key)
        } else {
            userDefaults.removeObjectForKey(key)
        }
    }

    override suspend fun getString(key: String): String? {
        return userDefaults.stringForKey(key)
    }

    override suspend fun putInt(key: String, value: Int?) {
        if (value != null) {
            userDefaults.setInteger(value.toLong(), key)
        } else {
            userDefaults.removeObjectForKey(key)
        }
    }

    override suspend fun getInt(key: String): Int? {
        if (userDefaults.objectForKey(key) == null) {
            return null
        }
        return userDefaults.integerForKey(key).toInt()
    }

    override suspend fun putBoolean(key: String, value: Boolean?) {
        if (value != null) {
            userDefaults.setBool(value, key)
        } else {
            userDefaults.removeObjectForKey(key)
        }
    }

    override suspend fun getBoolean(key: String): Boolean? {
        if (userDefaults.objectForKey(key) == null) {
            return null
        }
        return userDefaults.boolForKey(key)
    }

    override suspend fun putLong(key: String, value: Long?) {
        // NSUserDefaults doesn't have a Long type, store as NSNumber
        if (value != null) {
            userDefaults.setObject(value.toString(), key)
        } else {
            userDefaults.removeObjectForKey(key)
        }
    }

    override suspend fun getLong(key: String): Long? {
        val str = userDefaults.stringForKey(key)
        return str?.toLongOrNull()
    }

    override suspend fun remove(key: String) {
        userDefaults.removeObjectForKey(key)
    }

    override suspend fun clearAll() {
        // Clear known keys in userDefaults
        // Note: NSUserDefaults doesn't provide a simple way to clear all keys
        // In production, you'd track the keys you've set
        val knownKeys: List<String> = emptyList()
        knownKeys.forEach { key: String ->
            userDefaults.removeObjectForKey(key)
        }
    }
}
