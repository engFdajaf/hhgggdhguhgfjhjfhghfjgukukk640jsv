/*
 * Copyright @exteraGram, 2022-2026
 * Licensed under the GNU GPL v. 3 or later, with the additional terms
 * in ADDITIONAL_TERMS.md at the root of the repository.
 */
package com.exteragram.messenger.preferences

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.MessagesController
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_account
import org.telegram.tgnet.tl.TL_update

/** Per-account protection. All public entry points are safe to call from update/startup code. */
object SessionProtectionController {
    private const val ENABLED_KEY = "sgram_session_protection_enabled"
    private const val TRUSTED_KEY = "sgram_session_protection_trusted_hashes"
    private const val MAX_VISIBILITY_RETRIES = 3
    private const val RETRY_DELAY_MS = 2_000L
    private val handler = Handler(Looper.getMainLooper())

    @JvmStatic
    fun isEnabled(account: Int): Boolean = prefs(account).getBoolean(ENABLED_KEY, false)

    /** Fetch and persist trusted baseline before turning protection on. */
    @JvmStatic
    fun enable(account: Int, completion: (Boolean) -> Unit = {}) {
        ConnectionsManager.getInstance(account).sendRequest(TL_account.getAuthorizations()) { response, error ->
            AndroidUtilities.runOnUIThread {
                if (error != null || response !is TL_account.authorizations) {
                    completion(false)
                    return@runOnUIThread
                }
                val trusted = response.authorizations.map { it.hash }.toSet()
                prefs(account).edit()
                    .putString(TRUSTED_KEY, trusted.joinToString(","))
                    .putBoolean(ENABLED_KEY, true)
                    .apply()
                completion(true)
            }
        }
    }

    @JvmStatic
    fun disable(account: Int) {
        prefs(account).edit().putBoolean(ENABLED_KEY, false).apply()
    }

    /** Entry point for TL_update.TL_updateNewAuthorization updates. */
    @JvmStatic
    fun onNewAuthorization(account: Int, update: TL_update.TL_updateNewAuthorization) {
        if (!isEnabled(account)) return
        inspectCandidate(account, update.hash, 0)
    }

    /** Call on startup/reconnect: audits every currently active authorization against the enable-time baseline. */
    @JvmStatic
    fun auditActiveSessions(account: Int) {
        if (!isEnabled(account)) return
        fetchAuthorizations(account) { auths ->
            if (!isEnabled(account) || auths == null) return@fetchAuthorizations
            val trusted = trustedHashes(account)
            auths.forEach { authorization ->
                if (authorization.flags and 1 == 0 && authorization.hash !in trusted) {
                    // Re-fetch each candidate immediately before any reset; never act on stale list data.
                    inspectCandidate(account, authorization.hash, 0)
                }
            }
        }
    }

    private fun inspectCandidate(account: Int, hash: Long, attempt: Int) {
        if (!isEnabled(account) || hash in trustedHashes(account)) return
        fetchAuthorizations(account) { auths ->
            if (!isEnabled(account) || hash in trustedHashes(account) || auths == null) return@fetchAuthorizations
            val authorization = auths.firstOrNull { it.hash == hash }
            if (authorization == null) {
                if (attempt < MAX_VISIBILITY_RETRIES) {
                    handler.postDelayed({ inspectCandidate(account, hash, attempt + 1) }, RETRY_DELAY_MS)
                }
                return@fetchAuthorizations
            }
            // Bit zero marks this device's current authorization. It must never be terminated.
            if (authorization.flags and 1 == 0) {
                val request = TL_account.resetAuthorization().apply { this.hash = hash }
                ConnectionsManager.getInstance(account).sendRequest(request) { _, _ -> }
            }
        }
    }

    private fun fetchAuthorizations(account: Int, callback: (List<TLRPC.TL_authorization>?) -> Unit) {
        ConnectionsManager.getInstance(account).sendRequest(TL_account.getAuthorizations()) { response, error ->
            AndroidUtilities.runOnUIThread {
                callback(if (error == null && response is TL_account.authorizations) response.authorizations else null)
            }
        }
    }

    private fun trustedHashes(account: Int): Set<Long> = prefs(account).getString(TRUSTED_KEY, "")!!
        .split(',').mapNotNull { it.toLongOrNull() }.toSet()

    private fun prefs(account: Int): SharedPreferences = MessagesController.getMainSettings(account)
}
