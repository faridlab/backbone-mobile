//
//  KeychainHelper.swift
//  iosApp
//
//  Swift bridging code for secure Keychain storage on iOS.
//  This file should be added to the iOS Xcode project.
//
//  To use from Kotlin:
//  ```kotlin
//  // Call Swift function from Kotlin
//  KeychainHelper.set(key: "access_token", value: "token_value")
//  val token = KeychainHelper.get(key: "access_token")
//  ```
//

import Foundation
import Security

// MARK: - Keychain Helper
@objc public class KeychainHelper: NSObject {

    private static let service = "id.startapp.keychain"
    private static let accessGroup: String? = nil // Set to your app group if using app extensions

    /// Store a string value in Keychain
    @objc public static func set(key: String, value: String) -> Bool {
        guard let data = value.data(using: .utf8) else { return false }

        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        ]

        // Add access group if provided
        var finalQuery = query
        if let accessGroup = accessGroup {
            finalQuery[kSecAttrAccessGroup as String] = accessGroup
        }

        // Delete any existing value first
        SecItemDelete(finalQuery as CFDictionary)

        // Add new value
        let status = SecItemAdd(finalQuery as CFDictionary, nil)
        return status == errSecSuccess
    }

    /// Get a string value from Keychain
    @objc public static func get(key: String) -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]

        // Add access group if provided
        var finalQuery = query
        if let accessGroup = accessGroup {
            finalQuery[kSecAttrAccessGroup as String] = accessGroup
        }

        var result: AnyObject?
        let status = SecItemCopyMatching(finalQuery as CFDictionary, &result)

        guard status == errSecSuccess,
              let data = result as? Data,
              let value = String(data: data, encoding: .utf8) else {
            return nil
        }

        return value
    }

    /// Delete a value from Keychain
    @objc public static func delete(key: String) -> Bool {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key
        ]

        // Add access group if provided
        var finalQuery = query
        if let accessGroup = accessGroup {
            finalQuery[kSecAttrAccessGroup as String] = accessGroup
        }

        let status = SecItemDelete(finalQuery as CFDictionary)
        return status == errSecSuccess || status == errSecItemNotFound
    }

    /// Clear all values from Keychain for this service
    @objc public static func clearAll() -> Bool {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service
        ]

        // Add access group if provided
        var finalQuery = query
        if let accessGroup = accessGroup {
            finalQuery[kSecAttrAccessGroup as String] = accessGroup
        }

        let status = SecItemDelete(finalQuery as CFDictionary)
        return status == errSecSuccess || status == errSecItemNotFound
    }
}
