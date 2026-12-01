package org.lifedroid.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Credentials (OAuth tokens) encrypted with a non-exportable AES key in the Android Keystore.
 *
 * Kept apart from the configuration so that exporting or sharing a configuration can never leak
 * them. App data is also excluded from backups.
 */
class SecretStore(private val file: File) {

    private val serializer = MapSerializer(String.serializer(), String.serializer())

    @Synchronized
    fun get(key: String): String? = readAll()[key]

    @Synchronized
    fun put(values: Map<String, String?>) {
        val current = readAll().toMutableMap()
        for ((k, v) in values) if (v == null) current.remove(k) else current[k] = v
        writeAll(current)
    }

    @Synchronized
    fun remove(vararg keys: String) = put(keys.associateWith { null })

    private fun readAll(): Map<String, String> {
        if (!file.isFile) return emptyMap()
        return try {
            val bytes = file.readBytes()
            val iv = bytes.copyOfRange(0, IV_SIZE)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            Json.decodeFromString(serializer, String(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE), Charsets.UTF_8))
        } catch (e: Exception) {
            // The key can be lost, e.g. after a device restore. The user has to sign in again.
            Log.w(TAG, "Could not decrypt secrets; discarding them", e)
            file.delete()
            emptyMap()
        }
    }

    private fun writeAll(values: Map<String, String>) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(Json.encodeToString(serializer, values).toByteArray(Charsets.UTF_8))
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeBytes(cipher.iv + encrypted)
        if (!tmp.renameTo(file)) tmp.delete()
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val TAG = "SecretStore"
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "lifedroid-secrets"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
