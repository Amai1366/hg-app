package com.hebeu.jw.parcel

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 本机保存的快递会话：恢复授权必需的加密凭据，以及是否需要设备锁保护的本地状态。 */
data class StoredParcelSession(val credential: ParcelCredential, val deviceLock: Boolean)

/** 独立于教务缓存和校园卡会话的快递存储。 */
interface ParcelSessionStore {
    suspend fun load(): StoredParcelSession?
    suspend fun save(credential: ParcelCredential, deviceLock: Boolean): Boolean
    suspend fun clear()
}

/**
 * 快递专用的加密存储：独立的 SharedPreferences 文件和独立的 Android Keystore 密钥别名，
 * 不读写教务的 `jw_secure` / `jw_prefs`，也不写入普通教务缓存。
 *
 * 只保存恢复授权所需的凭据、有效期和本地保护状态；包裹摘要和取件码只驻留内存。
 */
internal class EncryptedParcelSessionStore(context: Context, sourceId: String = "legacy") : ParcelSessionStore {
    init { require(sourceId.matches(Regex("[a-z0-9_-]{1,48}"))) }
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val cipher = ParcelCipher(if (sourceId == "legacy") "hebeu_parcel_master_key" else "hebeu_parcel_${sourceId}_key")
    private val sessionKey = if (sourceId == "legacy") KEY else "${KEY}_$sourceId"

    @Serializable
    private data class Saved(
        val authId: String,
        val token: String,
        val expiresAt: Long,
        val deviceLock: Boolean,
        val refreshToken: String? = null,
    )

    override suspend fun load(): StoredParcelSession? = lock.withLock {
        withContext(Dispatchers.IO) {
            val blob = prefs.getString(sessionKey, null) ?: return@withContext null
            val plain = cipher.decrypt(blob)
            val saved = plain?.let { runCatching { Json.decodeFromString<Saved>(it) }.getOrNull() }
            if (saved == null) {
                prefs.edit().remove(sessionKey).commit()
                return@withContext null
            }
            StoredParcelSession(
                ParcelCredential(saved.authId, saved.token, saved.expiresAt, saved.refreshToken),
                saved.deviceLock,
            )
        }
    }

    override suspend fun save(credential: ParcelCredential, deviceLock: Boolean): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            val plain = Json.encodeToString(
                Saved(credential.authId, credential.token, credential.expiresAt, deviceLock, credential.refreshToken)
            )
            val blob = cipher.encrypt(plain) ?: return@withContext false
            prefs.edit().putString(sessionKey, blob).commit()
        }
    }

    override suspend fun clear() = lock.withLock {
        withContext(Dispatchers.IO) {
            prefs.edit().remove(sessionKey).commit()
            Unit
        }
    }

    companion object {
        private const val PREFS_NAME = "parcel_secure"
        private const val KEY = "parcel_session"
    }
}

internal class ParcelCipher(private val alias: String) {
    private val keyStore: KeyStore? by lazy {
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }.getOrNull()
    }

    private fun key(): SecretKey? {
        val ks = keyStore ?: return null
        return try {
            (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey ?: run {
                val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                generator.init(
                    KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
                generator.generateKey()
            }
        } catch (e: Exception) {
            Log.w(TAG, "parcel keystore unavailable")
            null
        }
    }

    fun encrypt(plain: String): String? = try {
        val secret = key() ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret)
        val cipherText = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(cipherText, Base64.NO_WRAP)
    } catch (e: Exception) {
        Log.w(TAG, "parcel encrypt failed")
        null
    }

    fun decrypt(blob: String): String? = try {
        val parts = blob.split(":")
        if (parts.size != 2) return null
        val secret = key() ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
    } catch (e: Exception) {
        Log.w(TAG, "parcel decrypt failed")
        null
    }

    companion object {
        private const val TAG = "ParcelCipher"
    }
}
