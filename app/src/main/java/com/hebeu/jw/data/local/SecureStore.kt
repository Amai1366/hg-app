package com.hebeu.jw.data.local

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

/**
 * 用 Android Keystore 的 AES/GCM 密钥加密保存敏感数据（Cookie、可选保存的密码）。
 * 旧版明文格式仅用于读取迁移。新记录写入必须成功加密。
 */
class SecureStore(context: Context) {
    private val prefs = context.getSharedPreferences("jw_secure", Context.MODE_PRIVATE)
    private val keyStore: KeyStore? by lazy {
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }.getOrNull()
    }

    private fun key(): SecretKey? {
        val ks = keyStore ?: return null
        return try {
            (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey ?: run {
                val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                gen.init(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
                gen.generateKey()
            }
        } catch (e: Exception) {
            Log.w(TAG, "keystore unavailable")
            null
        }
    }

    @Synchronized
    fun put(name: String, value: String): Boolean {
        return try {
            val k = key() ?: return false
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, k)
            val ct = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val blob = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
            prefs.edit().putString(name, blob).commit()
        } catch (e: Exception) {
            Log.w(TAG, "put failed")
            false
        }
    }

    @Synchronized
    fun get(name: String): String? {
        val stored = prefs.getString(name, null) ?: return null
        return try {
            if (stored.startsWith("plain:")) {
                return String(Base64.decode(stored.removePrefix("plain:"), Base64.NO_WRAP), Charsets.UTF_8)
            }
            val parts = stored.split(":")
            if (parts.size != 2) return null
            val k = key() ?: return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w(TAG, "get failed")
            null
        }
    }

    @Synchronized
    fun remove(name: String) {
        prefs.edit().remove(name).commit()
    }

    companion object {
        private const val TAG = "SecureStore"
        private const val ALIAS = "hebeu_jw_master_key"
    }
}
