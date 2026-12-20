package com.maidondemand.core.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.io.encoding.Base64

/**
 * [SecretStore] on Android. Each value is sealed with AES-256-GCM under a key that lives in the Android Keystore
 * (in secure hardware where the phone has it; the app can use the key but never read it), with the entry's name as
 * associated data so sealed values can't be swapped between entries. The sealed bytes are kept in their own private
 * preferences file, [FILE_NAME], which each app's `data_extraction_rules.xml` keeps out of backups and device
 * transfers; a copy would be useless anyway, as the key never leaves the phone.
 *
 * Not androidx.security-crypto's EncryptedSharedPreferences: that library is deprecated, and this is the same
 * scheme (a Keystore AES-GCM key over a preferences file) in a page of code with no dependency.
 */
class AndroidSecretStore(context: Context) : SecretStore {
    private val prefs = context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    // lazy is synchronized: two threads can't each create a key and orphan the other's values.
    private val key: SecretKey by lazy { loadOrCreateKey() }

    override fun getString(key: String): String? {
        val sealed = prefs.getString(key, null) ?: return null
        return try {
            open(key, Base64.decode(sealed))
        } catch (e: GeneralSecurityException) {
            // The Keystore key is gone or changed (the data was restored onto another phone, or the Keystore was
            // reset), so this value can never be read again. Forget it: the user signs in again.
            remove(key)
            null
        } catch (e: IllegalArgumentException) {
            remove(key) // not Base64: a damaged file
            null
        }
    }

    // commit() rather than apply(), as in AndroidKeyValueStore: a sign-in is on disk before it is reported.
    override fun putString(key: String, value: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, this@AndroidSecretStore.key) }
        cipher.updateAAD(key.encodeToByteArray())
        val sealed = cipher.iv + cipher.doFinal(value.encodeToByteArray())
        check(prefs.edit().putString(key, Base64.encode(sealed)).commit()) { "Couldn't save a secret" }
    }

    override fun remove(key: String) { prefs.edit().remove(key).commit() }

    override fun clear() { prefs.edit().clear().commit() }

    private fun open(key: String, sealed: ByteArray): String {
        if (sealed.size <= IV_BYTES) throw GeneralSecurityException("Too short to be sealed")
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, this@AndroidSecretStore.key, GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
        }
        cipher.updateAAD(key.encodeToByteArray())
        return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES).decodeToString()
    }

    private fun loadOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply { init(spec) }.generateKey()
    }

    companion object {
        /** The preferences file that holds the sealed values; the backup rules name it. */
        const val FILE_NAME = "maid_on_demand_secrets"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "maid_on_demand_secrets"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12 // what the Keystore generates for GCM
        private const val TAG_BITS = 128
    }
}
