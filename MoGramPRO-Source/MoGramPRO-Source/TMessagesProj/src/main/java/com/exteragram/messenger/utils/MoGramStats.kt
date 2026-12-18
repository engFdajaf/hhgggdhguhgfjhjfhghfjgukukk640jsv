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
 * MoGram PRO anonymous install heartbeat: once every 24h each device posts a silent
 * message to the MoGram Telegram bot with a random per-device ID, the app version,
 * model and Android version. Unique device IDs in the chat = installed devices;
 * pings per day = active devices. No user data, no identifiers beyond a random ID.
 */
object MoGramStats {

    private const val BOT_TOKEN = "8613514591:AAEYVdSxAI4O1vckils2RcBtO89FagFkiZg"
    private const val CHAT_ID = "8220915719"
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
                val payload = JSONObject()
                    .put("chat_id", CHAT_ID)
                    .put("disable_notification", true)
                    .put("text", "📊 " + deviceId
                        + " | v" + BuildVars.BUILD_VERSION
                        + " | " + Build.MANUFACTURER + " " + Build.MODEL
                        + " | Android " + Build.VERSION.RELEASE)
                val conn = URL("https://api.telegram.org/bot$BOT_TOKEN/sendMessage").openConnection() as HttpURLConnection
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
