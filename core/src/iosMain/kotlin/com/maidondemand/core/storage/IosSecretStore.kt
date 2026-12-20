package com.maidondemand.core.storage

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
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
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * [SecretStore] on iOS: one Keychain generic password per key, under [service]. Readable once the phone has been
 * unlocked after it started (so a call made in the background still works), and never copied to another device: not
 * to an iCloud Keychain, a backup, or a new phone.
 *
 * The Keychain needs the app to be signed (an ad hoc "Sign to Run Locally" is enough in the simulator): an unsigned
 * build has no application-identifier entitlement, which the Keychain can refuse (errSecMissingEntitlement), and
 * [putString] then throws.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosSecretStore(private val service: String = "com.maidondemand.secrets") : SecretStore {

    override fun getString(key: String): String? = memScoped {
        val result = alloc<CFTypeRefVar>()
        val status = query(key, kSecReturnData to kCFBooleanTrue, kSecMatchLimit to kSecMatchLimitOne) {
            SecItemCopyMatching(it, result.ptr)
        }
        if (status != errSecSuccess) return null
        val data = CFBridgingRelease(result.value) as? NSData ?: return null
        NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString()
    }

    override fun putString(key: String, value: String) {
        remove(key)
        val data = CFBridgingRetain(NSString.create(string = value).dataUsingEncoding(NSUTF8StringEncoding))
        val status = try {
            query(key, kSecValueData to data, kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly) {
                SecItemAdd(it, null)
            }
        } finally {
            data?.let(::CFRelease)
        }
        check(status == errSecSuccess) { "The Keychain refused a secret (OSStatus $status)" }
    }

    override fun remove(key: String) {
        query(key) { SecItemDelete(it) }
    }

    override fun clear() {
        query(account = null) { SecItemDelete(it) }
    }

    /** Runs [call] with a query for this store's generic password [account] (every account when null) plus [extra]. */
    private inline fun <T> query(
        account: String?,
        vararg extra: Pair<CFStringRef?, CFTypeRef?>,
        call: (CFMutableDictionaryRef?) -> T,
    ): T {
        val serviceRef = CFBridgingRetain(service)
        val accountRef = account?.let { CFBridgingRetain(it) }
        val dictionary = CFDictionaryCreateMutable(null, 0.convert(), kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        try {
            CFDictionaryAddValue(dictionary, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(dictionary, kSecAttrService, serviceRef)
            if (accountRef != null) CFDictionaryAddValue(dictionary, kSecAttrAccount, accountRef)
            for ((name, value) in extra) CFDictionaryAddValue(dictionary, name, value)
            return call(dictionary)
        } finally {
            serviceRef?.let(::CFRelease)
            accountRef?.let(::CFRelease)
            dictionary?.let(::CFRelease)
        }
    }
}
