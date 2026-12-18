package com.exteragram.messenger.utils

import android.content.Context
import android.os.Build
import org.json.JSONObject
import org.telegram.messenger.BuildVars
import org.telegram.messenger.FileLog
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * MoGram PRO anonymous install heartbeat: once every 24h each device posts a
 * random per-device ID, the app version, model and Android version to the MoGram
 * API server (POST /api/ping). The server stores it in SQLite and the MoGram
 * Telegram bot shows the stats (/stats) to the admin only. No user data, no
 * identifiers beyond a random ID.
 */
object MoGramStats {

    private const val SERVER_BASE = MoGramUpdater.SERVER_BASE
    private const val PREFS = "mogramstats"
    private const val INTERVAL = 24L * 60 * 60 * 1000

    @JvmStatic
    fun heartbeat(context: Context) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val now = System.currentTimeMillis()
                if (now - prefs.getLong("lastPing", 0L) < INTERVAL) return@Thread
                prefs.edit().putLong("lastPing", now).apply()
                var deviceId = prefs.getString("deviceId", null)
                if (deviceId == null) {
                    deviceId = UUID.randomUUID().toString().substring(0, 8)
                    prefs.edit().putString("deviceId", deviceId).apply()
                }
                val ts = System.currentTimeMillis() / 1000
                val canonical = "$deviceId|${BuildVars.BUILD_VERSION}|$ts"
                val mac = javax.crypto.Mac.getInstance("HmacSHA256")
                mac.init(javax.crypto.spec.SecretKeySpec(MoGramUpdater.API_SECRET.toByteArray(), "HmacSHA256"))
                val sign = mac.doFinal(canonical.toByteArray()).joinToString("") { "%02x".format(it) }
                val payload = JSONObject()
                    .put("device_id", deviceId)
                    .put("version_code", BuildVars.BUILD_VERSION)
                    .put("model", Build.MANUFACTURER + " " + Build.MODEL)
                    .put("android", Build.VERSION.RELEASE)
                    .put("ts", ts)
                    .put("sign", sign)
                val conn = URL("$SERVER_BASE/api/ping").openConnection() as HttpURLConnection
                connection = conn
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.connectTimeout = 10000
                conn.readTimeout = 15000
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            } catch (t: Throwable) {
                FileLog.e(t)
            } finally {
                connection?.disconnect()
            }
        }.start()
    }
}
