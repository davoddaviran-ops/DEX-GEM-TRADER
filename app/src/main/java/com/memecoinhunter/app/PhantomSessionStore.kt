package com.memecoinhunter.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypted storage for Phantom's deeplink session material. Never stores wallet keys. */
internal class PhantomSessionStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    data class Record(
        val publicAddress: String,
        val session: String,
        val dappPublicKey: ByteArray,
        val dappSecretKey: ByteArray,
        val phantomPublicKey: ByteArray
    )

    @Synchronized
    fun save(record: Record) {
        val json = JSONObject()
            .put("publicAddress", record.publicAddress)
            .put("session", record.session)
            .put("dappPublicKey", encode(record.dappPublicKey))
            .put("dappSecretKey", encode(record.dappSecretKey))
            .put("phantomPublicKey", encode(record.phantomPublicKey))
            .toString()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
        val combined = cipher.iv + encrypted
        check(preferences.edit().putString(SESSION_KEY, encode(combined)).commit()) {
            "ذخیره امن نشست Phantom انجام نشد."
        }
    }

    @Synchronized
    fun load(): Record? {
        val stored = preferences.getString(SESSION_KEY, null) ?: return null
        return try {
            val combined = decode(stored)
            require(combined.size > GCM_IV_BYTES + GCM_TAG_BITS / 8)
            val iv = combined.copyOfRange(0, GCM_IV_BYTES)
            val encrypted = combined.copyOfRange(GCM_IV_BYTES, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = cipher.doFinal(encrypted)
            try {
                val json = JSONObject(String(plaintext, Charsets.UTF_8))
                val record = Record(
                    publicAddress = json.getString("publicAddress"),
                    session = json.getString("session"),
                    dappPublicKey = decode(json.getString("dappPublicKey")),
                    dappSecretKey = decode(json.getString("dappSecretKey")),
                    phantomPublicKey = decode(json.getString("phantomPublicKey"))
                )
                require(record.dappPublicKey.size == 32)
                require(record.dappSecretKey.size == 32)
                require(record.phantomPublicKey.size == 32)
                require(record.session.isNotBlank())
                record
            } finally {
                plaintext.fill(0)
            }
        } catch (_: Exception) {
            clear()
            null
        }
    }

    @Synchronized
    fun clear() {
        preferences.edit().remove(SESSION_KEY).commit()
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
            keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)

    companion object {
        private const val PREFS_NAME = "phantom_secure_session"
        private const val SESSION_KEY = "encrypted_session_v1"
        private const val KEY_ALIAS = "dex_gem_phantom_session_aes_v1"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
    }
}
