/*
 * MoGram Lite Developer API cryptographic primitives.
 *
 * Wire format is intentionally compatible with PyNaCl Box.encrypt():
 * base64(nonce[24] || authenticated_ciphertext). The separate request_nonce
 * is only for replay prevention and is never reused as the crypto_box nonce.
 */
package com.exteragram.messenger.api

import android.util.Base64
import com.goterl.lazysodium.LazySodiumAndroid
import com.goterl.lazysodium.SodiumAndroid
import com.goterl.lazysodium.interfaces.Box
import com.goterl.lazysodium.interfaces.Sign
import com.goterl.lazysodium.utils.KeyPair

internal data class MoGramSodiumKeyPair(
    val publicKey: ByteArray,
    val secretKey: ByteArray
)

internal object MoGramApiCrypto {
    private const val MAX_PLAINTEXT_BYTES = 64 * 1024
    private val sodium: LazySodiumAndroid by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LazySodiumAndroid(SodiumAndroid())
    }

    fun newBoxKeyPair(): MoGramSodiumKeyPair = sodium.cryptoBoxKeypair().toMoGramKeyPair()

    fun newSigningKeyPair(): MoGramSodiumKeyPair = sodium.cryptoSignKeypair().toMoGramKeyPair()

    /** Returns the same nonce||ciphertext byte sequence emitted by PyNaCl Box.encrypt(). */
    fun encryptBox(plaintext: ByteArray, recipientPublicKey: ByteArray, senderSecretKey: ByteArray): ByteArray {
        require(plaintext.size <= MAX_PLAINTEXT_BYTES) { "payload too large" }
        require(recipientPublicKey.size == Box.PUBLICKEYBYTES) { "invalid recipient public key" }
        require(senderSecretKey.size == Box.SECRETKEYBYTES) { "invalid sender secret key" }

        val nonce = sodium.nonce(Box.NONCEBYTES)
        val ciphertext = ByteArray(plaintext.size + Box.MACBYTES)
        check(
            sodium.cryptoBoxEasy(
                ciphertext,
                plaintext,
                plaintext.size.toLong(),
                nonce,
                recipientPublicKey,
                senderSecretKey
            )
        ) { "crypto_box encryption failed" }
        return nonce + ciphertext
    }

    /** Opens nonce||ciphertext emitted by either this wrapper or PyNaCl Box.encrypt(). */
    fun decryptBox(boxMessage: ByteArray, senderPublicKey: ByteArray, recipientSecretKey: ByteArray): ByteArray {
        require(senderPublicKey.size == Box.PUBLICKEYBYTES) { "invalid sender public key" }
        require(recipientSecretKey.size == Box.SECRETKEYBYTES) { "invalid recipient secret key" }
        require(boxMessage.size >= Box.NONCEBYTES + Box.MACBYTES) { "encrypted payload too short" }
        require(boxMessage.size <= MAX_PLAINTEXT_BYTES + Box.NONCEBYTES + Box.MACBYTES) { "encrypted payload too large" }

        val nonce = boxMessage.copyOfRange(0, Box.NONCEBYTES)
        val ciphertext = boxMessage.copyOfRange(Box.NONCEBYTES, boxMessage.size)
        val plaintext = ByteArray(ciphertext.size - Box.MACBYTES)
        check(
            sodium.cryptoBoxOpenEasy(
                plaintext,
                ciphertext,
                ciphertext.size.toLong(),
                nonce,
                senderPublicKey,
                recipientSecretKey
            )
        ) { "crypto_box authentication failed" }
        return plaintext
    }

    fun signDetached(message: ByteArray, signingSecretKey: ByteArray): ByteArray {
        require(signingSecretKey.size == Sign.SECRETKEYBYTES) { "invalid Ed25519 secret key" }
        val signature = ByteArray(Sign.BYTES)
        check(
            sodium.cryptoSignDetached(
                signature,
                message,
                message.size.toLong(),
                signingSecretKey
            )
        ) { "Ed25519 signing failed" }
        return signature
    }

    fun verifyDetached(signature: ByteArray, message: ByteArray, signingPublicKey: ByteArray): Boolean {
        if (signature.size != Sign.BYTES || signingPublicKey.size != Sign.PUBLICKEYBYTES) return false
        return sodium.cryptoSignVerifyDetached(signature, message, message.size, signingPublicKey)
    }

    fun newReplayNonce(): String = toHex(sodium.randomBytesBuf(24))

    fun requestSignatureMessage(clientId: String, timestampSeconds: Long, replayNonce: String, ciphertextBase64: String): ByteArray =
        "MOGRAM-REQ-v1\n$clientId\n$timestampSeconds\n$replayNonce\n$ciphertextBase64".toByteArray(Charsets.UTF_8)

    fun enrollmentSignatureMessage(clientId: String, timestampSeconds: Long, replayNonce: String, ciphertextBase64: String): ByteArray =
        "MOGRAM-ENROLL-v1\n$clientId\n$timestampSeconds\n$replayNonce\n$ciphertextBase64".toByteArray(Charsets.UTF_8)

    fun developerRequestSignatureMessage(clientId: String, timestampSeconds: Long, replayNonce: String, ciphertextBase64: String): ByteArray =
        "MOGRAM-REQ-DEV-v1\n$clientId\n$timestampSeconds\n$replayNonce\n$ciphertextBase64".toByteArray(Charsets.UTF_8)

    fun responseSignatureMessage(clientId: String, replayNonce: String, ciphertextBase64: String): ByteArray =
        "MOGRAM-RESP-v1\n$clientId\n$replayNonce\n$ciphertextBase64".toByteArray(Charsets.UTF_8)

    fun encodeBase64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    fun decodeBase64(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)

    fun toHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        val digits = "0123456789abcdef"
        for (byte in bytes) {
            val value = byte.toInt() and 0xff
            append(digits[value ushr 4])
            append(digits[value and 0x0f])
        }
    }

    fun fromHex(value: String): ByteArray {
        require(value.length % 2 == 0) { "hex string must have an even length" }
        return ByteArray(value.length / 2) { index ->
            val high = value[index * 2].digitToIntOrNull(16)
                ?: throw IllegalArgumentException("invalid hex string")
            val low = value[index * 2 + 1].digitToIntOrNull(16)
                ?: throw IllegalArgumentException("invalid hex string")
            ((high shl 4) or low).toByte()
        }
    }

    private fun KeyPair.toMoGramKeyPair(): MoGramSodiumKeyPair =
        MoGramSodiumKeyPair(publicKey.asBytes, secretKey.asBytes)
}
