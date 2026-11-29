import Foundation
import Security

enum KeychainSecret {
    private static func query(serviceSuffix: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: (Bundle.main.bundleIdentifier ?? "dev.mugla.poseidon") + "." + serviceSuffix,
            kSecAttrAccount as String: "personal"
        ]
    }

    static func read(serviceSuffix: String) throws -> String? {
        var lookup = query(serviceSuffix: serviceSuffix)
        lookup[kSecReturnData as String] = true
        var item: CFTypeRef?
        let status = SecItemCopyMatching(lookup as CFDictionary, &item)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = item as? Data, let key = String(data: data, encoding: .utf8)
        else { throw BriefError("Anahtar Zinciri okunamadı.") }
        return key
    }

    static func save(_ key: String, serviceSuffix: String) throws {
        let q = query(serviceSuffix: serviceSuffix)
        let changes: [String: Any] = [
            kSecValueData as String: Data(key.utf8),
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        ]
        var status = SecItemUpdate(q as CFDictionary, changes as CFDictionary)
        if status == errSecItemNotFound {
            status = SecItemAdd(q.merging(changes) { _, new in new } as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw BriefError("Anahtar bu cihaza kaydedilemedi.") }
    }

    static func remove(serviceSuffix: String) throws {
        let status = SecItemDelete(query(serviceSuffix: serviceSuffix) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw BriefError("Anahtar silinemedi.") }
    }
}

enum ClaudeKey {
    static func read() throws -> String? { try KeychainSecret.read(serviceSuffix: "claude") }
    static func save(_ key: String) throws { try KeychainSecret.save(key, serviceSuffix: "claude") }
    static func remove() throws { try KeychainSecret.remove(serviceSuffix: "claude") }
}

enum GeminiKey {
    static func read() throws -> String? { try KeychainSecret.read(serviceSuffix: "gemini") }
    static func save(_ key: String) throws { try KeychainSecret.save(key, serviceSuffix: "gemini") }
    static func remove() throws { try KeychainSecret.remove(serviceSuffix: "gemini") }
}
