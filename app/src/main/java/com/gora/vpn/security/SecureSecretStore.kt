package com.gora.vpn.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore-sealed secret store (SEC-02, FR-ACC-06, FR-MON-04).
 *
 * - Encryption key lives exclusively inside the Android Keystore (AES-256-GCM).
 * - Encrypted blobs are stored in `noBackupFilesDir/gora_secrets/` with atomic write
 *   (temp file + fsync + rename).
 * - Keys are hashed to safe filenames so no sensitive identifier appears on disk.
 * - Never logs secret values or decryption errors containing payloads.
 */
class SecureSecretStore(context: Context) {

    private val storeDir: File = File(context.noBackupFilesDir, DIR_NAME).apply { mkdirs() }
    private val lock = Any()

    fun put(key: String, value: String): Result<Unit> = synchronized(lock) {
        runCatching {
            val plaintext = value.toByteArray(StandardCharsets.UTF_8)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext)
            // Zeroize plaintext buffer best-effort
            plaintext.fill(0)

            val payload = ByteBuffer.allocate(1 + iv.size + ciphertext.size)
                .put(iv.size.toByte())
                .put(iv)
                .put(ciphertext)
                .array()

            val target = fileForKey(key)
            val tmp = File(storeDir, "${target.name}.tmp")
            FileOutputStream(tmp).use { out ->
                out.write(payload)
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            ciphertext.fill(0)
        }
    }

    fun getVerified(key: String): String? = synchronized(lock) {
        val target = fileForKey(key)
        if (!target.exists()) return null
        return runCatching {
            val raw = target.readBytes()
            if (raw.size < 2) return null
            val ivLen = raw[0].toInt() and 0xFF
            if (ivLen !in 12..16 || raw.size <= 1 + ivLen) return null
            val iv = raw.copyOfRange(1, 1 + ivLen)
            val ciphertext = raw.copyOfRange(1 + ivLen, raw.size)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = cipher.doFinal(ciphertext)
            val result = String(plaintext, StandardCharsets.UTF_8)
            plaintext.fill(0)
            result
        }.getOrNull()
    }

    fun contains(key: String): Boolean = synchronized(lock) {
        fileForKey(key).exists()
    }

    fun delete(key: String): Boolean = synchronized(lock) {
        val target = fileForKey(key)
        if (target.exists()) target.delete() else true
    }

    fun clearAll(): Boolean = synchronized(lock) {
        val ok = storeDir.listFiles()?.all { it.delete() } ?: true
        runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
        }
        ok
    }

    private fun fileForKey(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(StandardCharsets.UTF_8))
        val encoded = Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        return File(storeDir, "$encoded.bin")
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "gora_master_aes_gcm_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val DIR_NAME = "gora_secrets"

        const val KEY_ENTITLEMENT = "gora_entitlement_v1"
        const val KEY_PROXY_USERNAME = "proxy_shared_username"
        const val KEY_PROXY_PASSWORD = "proxy_shared_password"
        const val KEY_INSTALL_ID = "gora_random_install_id"
        fun profileSecretKey(profileId: String): String = "profile_secret_$profileId"
        fun chainSecretKey(chainId: String): String = "chain_secret_$chainId"
    }
}
