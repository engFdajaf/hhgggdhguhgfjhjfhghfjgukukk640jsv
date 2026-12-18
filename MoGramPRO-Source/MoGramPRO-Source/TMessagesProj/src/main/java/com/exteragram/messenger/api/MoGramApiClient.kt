package com.exteragram.messenger.api

import android.content.Context
import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Encrypted device-side transport for MoGram's developer API.
 * This class does not access Telegram state; callers must enforce local scopes and UI consent.
 */
internal class MoGramApiClient(context: Context, private val serverUrl: String) {
    private val appContext = context.applicationContext
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    data class EnrollmentResult(val deviceId: String, val developerApiKey: String)
    data class ApiResponse(val data: JSONObject)

    /**
     * Enrolls only after the user has independently pinned both server public keys.
     * The enrollment code is encrypted to the server, and returned credentials are
     * accepted only after the server signature verifies against the pinned key.
     */
    fun enroll(enrollmentCode: String, serverBoxPublicKeyHex: String, serverSigningPublicKeyHex: String): EnrollmentResult {
        require(enrollmentCode.isNotBlank()) { "enrollment code is required" }
        val boxPublic = MoGramApiCrypto.fromHex(serverBoxPublicKeyHex.trim())
        val signingPublic = MoGramApiCrypto.fromHex(serverSigningPublicKeyHex.trim())
        require(boxPublic.size == 32 && signingPublic.size == 32) { "server public keys must be 32 bytes" }
        MoGramApiIdentityStore.saveSecret(appContext, SECRET_SERVER_BOX_KEY, serverBoxPublicKeyHex.trim().lowercase())
        MoGramApiIdentityStore.saveSecret(appContext, SECRET_SERVER_SIGN_KEY, serverSigningPublicKeyHex.trim().lowercase())

        val deviceId = MoGramApiIdentityStore.readSecret(appContext, SECRET_DEVICE_ID)
            ?: UUID.randomUUID().toString().replace("-", "").also {
                MoGramApiIdentityStore.saveSecret(appContext, SECRET_DEVICE_ID, it)
            }
        val identity = MoGramApiIdentityStore.getPublicIdentity(appContext)
        val replayNonce = MoGramApiCrypto.newReplayNonce()
        val timestamp = System.currentTimeMillis() / 1000L
        val plaintext = JSONObject()
            .put("action", "enroll")
            .put("enrollment_code", enrollmentCode)
            .toString().toByteArray(Charsets.UTF_8)
        val ciphertext = MoGramApiCrypto.encodeBase64(
            MoGramApiIdentityStore.encryptForPeer(appContext, plaintext, boxPublic)
        )
        val signature = MoGramApiIdentityStore.sign(
            appContext,
            MoGramApiCrypto.enrollmentSignatureMessage(deviceId, timestamp, replayNonce, ciphertext)
        )
        val envelope = JSONObject()
            .put("device_id", deviceId)
            .put("box_public_key_hex", MoGramApiCrypto.toHex(identity.boxPublicKey))
            .put("signing_public_key_hex", MoGramApiCrypto.toHex(identity.signingPublicKey))
            .put("timestamp", timestamp)
            .put("nonce", replayNonce)
            .put("ciphertext", ciphertext)
            .put("signature_hex", MoGramApiCrypto.toHex(signature))

        val response = post("/api/v1/enroll", envelope)
        val decrypted = openSignedResponse(response, deviceId, replayNonce, boxPublic, signingPublic)
        val deviceToken = decrypted.optString("device_token")
        val apiKey = decrypted.optString("developer_api_key")
        require(deviceToken.isNotBlank() && apiKey.isNotBlank()) { "enrollment response omitted credentials" }
        MoGramApiIdentityStore.saveSecret(appContext, SECRET_DEVICE_TOKEN, deviceToken)
        MoGramApiIdentityStore.saveSecret(appContext, SECRET_DEVELOPER_API_KEY, apiKey)
        MoGramApiIdentityStore.saveSecret(appContext, SECRET_DEVICE_ID, deviceId)
        MoGramApiIdentityStore.deleteSecret(appContext, SECRET_ENROLLMENT_CODE)
        return EnrollmentResult(deviceId, apiKey)
    }

    fun poll(waitSeconds: Int = 0): JSONObject? {
        require(waitSeconds in 0..25)
        check(MoGramApiPreferences.isEnabled(appContext)) { "developer API is disabled on this device" }
        val response = deviceRequest(
            "/api/v1/secure/device/poll",
            JSONObject().put("device_token", requiredSecret(SECRET_DEVICE_TOKEN)).put("wait_seconds", waitSeconds)
        )
        val job = response.data.optJSONObject("job") ?: return null
        if (job.isNull("opaque_command_ciphertext")) return null
        val commandBytes = MoGramApiCrypto.decodeBase64(job.getString("opaque_command_ciphertext"))
        val serverBoxKey = MoGramApiCrypto.fromHex(requiredSecret(SECRET_SERVER_BOX_KEY))
        val commandPlaintext = MoGramApiIdentityStore.decryptFromPeer(appContext, commandBytes, serverBoxKey)
        return JSONObject(commandPlaintext.toString(Charsets.UTF_8)).put("job_id", job.getString("job_id"))
    }

    fun complete(
        jobId: String,
        operation: String,
        decision: String,
        developerReplyPublicKeyHex: String?,
        resultJson: JSONObject?,
        localAuthorized: Boolean,
        userConfirmed: Boolean
    ): JSONObject {
        require(decision == "approved" || decision == "denied")
        if (decision == "approved") {
            check(MoGramApiPreferences.isEnabled(appContext)) { "developer API is disabled on this device" }
            check(isOperationAllowed(operation)) { "this operation is not permitted by the local API scopes" }
            check(localAuthorized) { "the app must locally authorize the operation" }
            if (operation in MUTATING_OPERATIONS) check(userConfirmed) { "this change requires explicit user confirmation" }
        }
        val resultCiphertext = if (decision == "approved" && resultJson != null) {
            val replyPublicKey = MoGramApiCrypto.fromHex(
                developerReplyPublicKeyHex ?: throw IllegalArgumentException("developer reply key missing")
            )
            require(replyPublicKey.size == 32) { "developer reply key must be 32 bytes" }
            val resultBytes = resultJson.toString().toByteArray(Charsets.UTF_8)
            MoGramApiCrypto.encodeBase64(MoGramApiIdentityStore.encryptForPeer(appContext, resultBytes, replyPublicKey))
        } else {
            // An authenticated empty ciphertext still satisfies the server's typed completion envelope.
            val serverBoxKey = MoGramApiCrypto.fromHex(requiredSecret(SECRET_SERVER_BOX_KEY))
            MoGramApiCrypto.encodeBase64(
                MoGramApiIdentityStore.encryptForPeer(
                    appContext,
                    JSONObject().put("status", decision).toString().toByteArray(Charsets.UTF_8),
                    serverBoxKey
                )
            )
        }
        val payload = JSONObject()
            .put("device_token", requiredSecret(SECRET_DEVICE_TOKEN))
            .put("job_id", jobId)
            .put("decision", decision)
            .put("result_ciphertext", resultCiphertext)
            .put("local_authorized", localAuthorized)
            .put("user_confirmed", userConfirmed)
        return deviceRequest("/api/v1/secure/device/complete", payload).data
    }

    fun revokeApiDevice(): JSONObject {
        val response = deviceRequest(
            "/api/v1/secure/device/revoke",
            JSONObject().put("device_token", requiredSecret(SECRET_DEVICE_TOKEN)).put("confirm_local_revoke", true)
        )
        MoGramApiIdentityStore.deleteSecret(appContext, SECRET_DEVICE_TOKEN)
        MoGramApiIdentityStore.deleteSecret(appContext, SECRET_DEVELOPER_API_KEY)
        return response.data
    }

    /** Fetches the server's public keys from the default endpoint, for keyless enrollment. */
    fun fetchServerKeys(): Pair<String, String> {
        val url = serverUrl.trimEnd('/') + "/api/v1/server-keys"
        val request = Request.Builder().url(url).get().header("Accept", "application/json").build()
        try {
            http.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("server keys returned HTTP ${response.code}: ${body.take(128)}")
                }
                val json = JSONObject(body)
                val boxKey = json.optString("box_public_key_hex").trim().lowercase()
                val signKey = json.optString("signing_public_key_hex").trim().lowercase()
                require(boxKey.length == 64 && signKey.length == 64) { "server keys response invalid" }
                return Pair(boxKey, signKey)
            }
        } catch (error: IOException) {
            throw IOException("Could not reach the MoGram API server", error)
        }
    }

    /** Replaces the device's developer API key on the server with a locally generated one. */
    fun rotateApiKey(newApiKey: String): JSONObject {
        require(newApiKey.matches(Regex("mg_[0-9a-f]{48}|[0-9a-f]{64}"))) { "invalid API key format" }
        val response = deviceRequest(
            "/api/v1/secure/device/rotate-key",
            JSONObject().put("device_token", requiredSecret(SECRET_DEVICE_TOKEN)).put("new_api_key", newApiKey)
        )
        MoGramApiIdentityStore.saveSecret(appContext, SECRET_DEVELOPER_API_KEY, newApiKey)
        return response.data
    }

    fun getDeviceId(): String? = MoGramApiIdentityStore.readSecret(appContext, SECRET_DEVICE_ID)

    fun getDeveloperApiKey(): String? = MoGramApiIdentityStore.readSecret(appContext, SECRET_DEVELOPER_API_KEY)

    private fun deviceRequest(path: String, payload: JSONObject): ApiResponse {
        val deviceId = requiredSecret(SECRET_DEVICE_ID)
        val serverBoxKey = MoGramApiCrypto.fromHex(requiredSecret(SECRET_SERVER_BOX_KEY))
        val serverSignKey = MoGramApiCrypto.fromHex(requiredSecret(SECRET_SERVER_SIGN_KEY))
        val nonce = MoGramApiCrypto.newReplayNonce()
        val timestamp = System.currentTimeMillis() / 1000L
        val ciphertext = MoGramApiCrypto.encodeBase64(
            MoGramApiIdentityStore.encryptForPeer(appContext, payload.toString().toByteArray(Charsets.UTF_8), serverBoxKey)
        )
        val signature = MoGramApiIdentityStore.sign(
            appContext,
            MoGramApiCrypto.requestSignatureMessage(deviceId, timestamp, nonce, ciphertext)
        )
        val envelope = JSONObject()
            .put("device_id", deviceId)
            .put("timestamp", timestamp)
            .put("nonce", nonce)
            .put("ciphertext", ciphertext)
            .put("signature_hex", MoGramApiCrypto.toHex(signature))
        val response = post(path, envelope)
        return ApiResponse(openSignedResponse(response, deviceId, nonce, serverBoxKey, serverSignKey))
    }

    private fun openSignedResponse(
        envelope: JSONObject,
        deviceId: String,
        requestNonce: String,
        serverBoxPublicKey: ByteArray,
        serverSigningPublicKey: ByteArray
    ): JSONObject {
        require(envelope.optString("device_id") == deviceId) { "response device mismatch" }
        require(envelope.optString("request_nonce") == requestNonce) { "response nonce mismatch" }
        val ciphertext = envelope.optString("ciphertext")
        val signature = MoGramApiCrypto.fromHex(envelope.optString("signature_hex"))
        require(
            MoGramApiCrypto.verifyDetached(
                signature,
                MoGramApiCrypto.responseSignatureMessage(deviceId, requestNonce, ciphertext),
                serverSigningPublicKey
            )
        ) { "server response signature invalid" }
        val plaintext = MoGramApiIdentityStore.decryptFromPeer(
            appContext,
            MoGramApiCrypto.decodeBase64(ciphertext),
            serverBoxPublicKey
        )
        return JSONObject(plaintext.toString(Charsets.UTF_8))
    }

    private fun post(path: String, payload: JSONObject): JSONObject {
        val url = serverUrl.trimEnd('/') + path
        val body = payload.toString().toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder().url(url).post(body).header("Accept", "application/json").build()
        try {
            http.newCall(request).execute().use { response ->
                val responseText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("API returned HTTP ${response.code}: ${responseText.take(256)}")
                }
                return JSONObject(responseText)
            }
        } catch (error: IOException) {
            throw IOException("Could not reach the MoGram API server", error)
        }
    }

    private fun requiredSecret(name: String): String =
        MoGramApiIdentityStore.readSecret(appContext, name)
            ?: throw IllegalStateException("API device is not enrolled")

    private fun isOperationAllowed(operation: String): Boolean {
        val scope = when (operation) {
            "accounts.list" -> MoGramApiScope.ACCOUNT_LIST
            "chats.list" -> MoGramApiScope.CHAT_LIST
            "messages.read" -> MoGramApiScope.MESSAGE_READ
            "profile.set_name" -> MoGramApiScope.PROFILE_NAME
            "profile.set_bio" -> MoGramApiScope.PROFILE_BIO
            "profile.set_photo" -> MoGramApiScope.PROFILE_PHOTO
            "account.logout" -> MoGramApiScope.LOCAL_LOGOUT
            else -> return false
        }
        return MoGramApiPreferences.isScopeEnabled(appContext, scope)
    }

    companion object {
        private val MUTATING_OPERATIONS = setOf(
            "profile.set_name", "profile.set_bio", "profile.set_photo", "account.logout"
        )
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val SECRET_SERVER_BOX_KEY = "server_box_public_key"
        const val SECRET_SERVER_SIGN_KEY = "server_signing_public_key"
        const val SECRET_DEVICE_ID = "device_id"
        const val SECRET_DEVICE_TOKEN = "device_token"
        const val SECRET_DEVELOPER_API_KEY = "developer_api_key"
        const val SECRET_ENROLLMENT_CODE = "enrollment_code"
    }
}
