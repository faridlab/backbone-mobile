package id.startapp.infrastructure.storage

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * Small text values in the iOS Keychain, kept on this device only.
 *
 * Items are readable after the first unlock, because background sync needs them while the screen is locked.
 * An unexpected Keychain status throws: reading it as "no value" would make a caller replace a secret that
 * still exists.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal object Keychain {

    private const val SERVICE = "id.startapp.keychain"

    fun set(account: String, value: String) {
        delete(account)
        val data = NSString.create(string = value).dataUsingEncoding(NSUTF8StringEncoding)
        val status = withQuery(account) { query ->
            CFDictionaryAddValue(query, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
            query.addBridged(kSecValueData, data)
            SecItemAdd(query, null)
        }
        check(status == errSecSuccess) { "Keychain write failed with status $status" }
    }

    fun get(account: String): String? = memScoped {
        val result = alloc<CFTypeRefVar>()
        val status = withQuery(account) { query ->
            CFDictionaryAddValue(query, kSecReturnData, kCFBooleanTrue)
            SecItemCopyMatching(query, result.ptr)
        }
        if (status == errSecItemNotFound) return@memScoped null
        check(status == errSecSuccess) { "Keychain read failed with status $status" }

        val data = CFBridgingRelease(result.value) as NSData
        NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString()
    }

    fun delete(account: String) {
        val status = withQuery(account) { query -> SecItemDelete(query) }
        check(status == errSecSuccess || status == errSecItemNotFound) {
            "Keychain delete failed with status $status"
        }
    }

    private fun withQuery(account: String, block: (CFMutableDictionaryRef?) -> Int): Int {
        val query = CFDictionaryCreateMutable(
            null,
            0,
            kCFTypeDictionaryKeyCallBacks.ptr,
            kCFTypeDictionaryValueCallBacks.ptr,
        )
        try {
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            query.addBridged(kSecAttrService, SERVICE)
            query.addBridged(kSecAttrAccount, account)
            return block(query)
        } finally {
            CFRelease(query)
        }
    }

    /** The dictionary keeps its own reference, so the one taken for bridging is released here. */
    private fun CFMutableDictionaryRef?.addBridged(key: CFStringRef?, value: Any?) {
        val bridged = CFBridgingRetain(value)
        CFDictionaryAddValue(this, key, bridged)
        CFRelease(bridged)
    }
}
