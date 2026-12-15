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
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_account
import org.telegram.tgnet.tl.TL_update
import com.exteragram.messenger.utils.MoGramSecurityLog

/** Per-account protection. All public entry points are safe to call from update/startup code. */
object SessionProtectionController {
    private const val ENABLED_KEY = "sgram_session_protection_enabled"
    private const val TRUSTED_KEY = "sgram_session_protection_trusted_hashes"
    private const val MAX_VISIBILITY_RETRIES = 3
    private const val RETRY_DELAY_MS = 2_000L
    private const val PERIODIC_AUDIT_MS = 10 * 60_000L
    private val handler = Handler(Looper.getMainLooper())
    private var periodicScheduled = false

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
                MoGramSecurityLog.log(account, MoGramSecurityLog.TYPE_PROTECTION_ON,
                    "Session protection enabled, baseline " + trusted.size + " trusted sessions")
                schedulePeriodicAudit()
                completion(true)
            }
        }
    }

    @JvmStatic
    fun disable(account: Int) {
        prefs(account).edit().putBoolean(ENABLED_KEY, false).apply()
        MoGramSecurityLog.log(account, MoGramSecurityLog.TYPE_PROTECTION_OFF, "Session protection disabled")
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
        schedulePeriodicAudit()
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

    /** Repeating audit every 10 minutes while protection is enabled on any account. */
    @JvmStatic
    fun schedulePeriodicAudit() {
        if (periodicScheduled) return
        periodicScheduled = true
        handler.postDelayed({
            periodicScheduled = false
            try {
                for (a in 0 until org.telegram.messenger.UserConfig.MAX_ACCOUNT_COUNT) {
                    val uc = org.telegram.messenger.UserConfig.getInstance(a)
                    if (uc.isClientActivated) {
                        auditActiveSessions(a)
                    }
                }
            } catch (t: Throwable) {
                org.telegram.messenger.FileLog.e(t)
            }
        }, PERIODIC_AUDIT_MS)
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
                MoGramSecurityLog.log(account, MoGramSecurityLog.TYPE_NEW_SESSION, describe(authorization))
                val request = TL_account.resetAuthorization().apply { this.hash = hash }
                ConnectionsManager.getInstance(account).sendRequest(request) { _, error ->
                    AndroidUtilities.runOnUIThread {
                        if (error == null) {
                            MoGramSecurityLog.log(account, MoGramSecurityLog.TYPE_SESSION_KILLED, describe(authorization))
                            notifyTerminated(account, authorization)
                        } else {
                            MoGramSecurityLog.log(account, "session_kill_failed", describe(authorization) + " | error=" + error.text)
                        }
                    }
                }
            }
        }
    }

    /** Human-readable, detailed fingerprint of a session for the security log / notification. */
    @JvmStatic
    fun describe(a: TLRPC.TL_authorization): String {
        return buildString {
            append("device=").append(nullSafe(a.device_model))
            append(" | platform=").append(nullSafe(a.platform))
            append(" | os=").append(nullSafe(a.system_version))
            append(" | app=").append(nullSafe(a.app_name)).append(" ").append(nullSafe(a.app_version))
            append(" | ip=").append(nullSafe(a.ip))
            append(" | country=").append(nullSafe(a.country))
            if (!a.region.isNullOrEmpty()) append("/").append(a.region)
            append(" | created=").append(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                .format(java.util.Date(a.date_created * 1000L)))
            append(" | hash=").append(java.lang.Long.toHexString(a.hash))
        }
    }

    private fun nullSafe(s: String?): String =
        if (s.isNullOrBlank()) "-" else s.trim()

    /** High-priority notification so the user instantly knows another session was terminated. */
    private fun notifyTerminated(account: Int, a: TLRPC.TL_authorization) {
        try {
            val ctx = ApplicationLoader.applicationContext
            val title = ctx.getString(R.string.MoGramSecurityNotificationTitle)
            val text = ctx.getString(R.string.MoGramSecurityNotificationText,
                nullSafe(a.device_model), nullSafe(a.country))
            val nm = ctx.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val channel = android.app.NotificationChannel(
                    "mogram_security", ctx.getString(R.string.MoGramSecurityChannel),
                    android.app.NotificationManager.IMPORTANCE_HIGH)
                nm.createNotificationChannel(channel)
            }
            val intent = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            val pi = android.app.PendingIntent.getActivity(ctx, 73120, intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
            val notif = androidx.core.app.NotificationCompat.Builder(ctx, "mogram_security")
                .setSmallIcon(R.drawable.outline_shield_check)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(73120, notif)
        } catch (t: Throwable) {
            org.telegram.messenger.FileLog.e(t)
        }
    }

    /** Terminates every other session (used by the manual "end all other sessions" action). */
    @JvmStatic
    fun terminateAllOtherSessions(account: Int, completion: (Int) -> Unit = {}) {
        fetchAuthorizations(account) { auths ->
            if (auths == null) return@fetchAuthorizations
            var killed = 0
            auths.filter { it.flags and 1 == 0 }.forEach { authorization ->
                val request = TL_account.resetAuthorization().apply { this.hash = authorization.hash }
                ConnectionsManager.getInstance(account).sendRequest(request) { _, _ -> }
                MoGramSecurityLog.log(account, MoGramSecurityLog.TYPE_SESSIONS_RESET, describe(authorization))
                killed++
            }
            AndroidUtilities.runOnUIThread { completion(killed) }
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
