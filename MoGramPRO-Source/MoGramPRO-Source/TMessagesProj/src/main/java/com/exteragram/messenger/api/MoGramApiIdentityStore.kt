package com.exteragram.messenger.api

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.goterl.lazysodium.interfaces.Box
import com.goterl.lazysodium.interfaces.Sign
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the API device identity encrypted by an AES-GCM key held in Android Keystore.
 * Telegram authorization/session material is never accepted or stored here.
 */
internal object MoGramApiIdentityStore {
    private const val PREFS_NAME = "mogram_lite_developer_api"
    private const val PREF_IDENTITY = "encrypted_identity_v1"
    private const val KEY_ALIAS = "mogram_lite_developer_api_aes_v1"
    private const val AES_IV_BYTES = 12
    private const val AES_TAG_BITS = 128
    private const val BUNDLE_BYTES = 32 + 32 + 32 + 64

    data class PublicIdentity(
        val boxPublicKey: ByteArray,
        val signingPublicKey: ByteArray
    )

    @Synchronized
    fun getPublicIdentity(context: Context): PublicIdentity {
        val bundle = loadOrCreateBundle(context.applicationContext)
        return try {
            PublicIdentity(
                boxPublicKey = bundle.copyOfRange(0, 32),
                signingPublicKey = bundle.copyOfRange(64, 96)
            )
        } finally {
            bundle.fill(0)
        }
    }

    @Synchronized
    fun sign(context: Context, message: ByteArray): ByteArray {
        val bundle = loadOrCreateBundle(context.applicationContext)
        return try {
            MoGramApiCrypto.signDetached(message, bundle.copyOfRange(96, BUNDLE_BYTES))
        } finally {
            bundle.fill(0)
        }
    }

    @Synchronized
    fun encryptForPeer(context: Context, plaintext: ByteArray, peerPublicKey: ByteArray): ByteArray {
        val bundle = loadOrCreateBundle(context.applicationContext)
        return try {
            MoGramApiCrypto.encryptBox(plaintext, peerPublicKey, bundle.copyOfRange(32, 64))
        } finally {
            bundle.fill(0)
        }
    }

    @Synchronized
    fun decryptFromPeer(context: Context, boxMessage: ByteArray, peerPublicKey: ByteArray): ByteArray {
        val bundle = loadOrCreateBundle(context.applicationContext)
        return try {
            MoGramApiCrypto.decryptBox(boxMessage, peerPublicKey, bundle.copyOfRange(32, 64))
        } finally {
            bundle.fill(0)
        }
    }

    @Synchronized
    fun saveSecret(context: Context, name: String, value: String) {
        val key = secretPreferenceKey(name)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateEncryptionKey())
        cipher.updateAAD(key.toByteArray(Charsets.UTF_8))
        val encrypted = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .apply()
    }

    @Synchronized
    fun readSecret(context: Context, name: String): String? {
        val key = secretPreferenceKey(name)
        val encoded = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(key, null) ?: return null
        val encrypted = Base64.decode(encoded, Base64.NO_WRAP)
        require(encrypted.size > AES_IV_BYTES) { "stored API secret is invalid" }
        val iv = encrypted.copyOfRange(0, AES_IV_BYTES)
        val ciphertext = encrypted.copyOfRange(AES_IV_BYTES, encrypted.size)
        val plaintext = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, getOrCreateEncryptionKey(), GCMParameterSpec(AES_TAG_BITS, iv))
            updateAAD(key.toByteArray(Charsets.UTF_8))
            doFinal(ciphertext)
        }
        return try {
            plaintext.toString(Charsets.UTF_8)
        } finally {
            plaintext.fill(0)
        }
    }

    @Synchronized
    fun deleteSecret(context: Context, name: String) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(secretPreferenceKey(name))
            .apply()
    }

    /** Removes the local API identity and Keystore key. Call only after explicit revoke/reset. */
    @Synchronized
    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().apply()
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
    }

    private fun secretPreferenceKey(name: String): String {
        require(name.matches(Regex("[a-zA-Z0-9_]{1,48}"))) { "invalid secret key name" }
        return "secret_$name"
    }

    private fun loadOrCreateBundle(context: Context): ByteArray {
        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val encoded = preferences.getString(PREF_IDENTITY, null)
        if (encoded != null) {
            val encrypted = Base64.decode(encoded, Base64.NO_WRAP)
            require(encrypted.size > AES_IV_BYTES) { "stored API identity is invalid" }
            val iv = encrypted.copyOfRange(0, AES_IV_BYTES)
            val ciphertext = encrypted.copyOfRange(AES_IV_BYTES, encrypted.size)
            val bundle = Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, getOrCreateEncryptionKey(), GCMParameterSpec(AES_TAG_BITS, iv))
                doFinal(ciphertext)
            }
            require(bundle.size == BUNDLE_BYTES) { "stored API identity has an invalid size" }
            return bundle
        }

        val boxKeys = MoGramApiCrypto.newBoxKeyPair()
        val signingKeys = MoGramApiCrypto.newSigningKeyPair()
        require(boxKeys.publicKey.size == Box.PUBLICKEYBYTES && boxKeys.secretKey.size == Box.SECRETKEYBYTES)
        require(signingKeys.publicKey.size == Sign.PUBLICKEYBYTES && signingKeys.secretKey.size == Sign.SECRETKEYBYTES)
        val bundle = boxKeys.publicKey + boxKeys.secretKey + signingKeys.publicKey + signingKeys.secretKey
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateEncryptionKey())
        val encrypted = cipher.iv + cipher.doFinal(bundle)
        preferences.edit()
            .putString(PREF_IDENTITY, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .apply()
        boxKeys.secretKey.fill(0)
        signingKeys.secretKey.fill(0)
        return bundle
    }

    private fun getOrCreateEncryptionKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
