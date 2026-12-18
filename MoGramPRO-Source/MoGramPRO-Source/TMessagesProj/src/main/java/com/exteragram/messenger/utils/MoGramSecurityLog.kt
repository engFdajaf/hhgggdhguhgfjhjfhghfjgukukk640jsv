/*
    MoGram PRO — Security audit log.
    JSONL file in internal storage, tamper-evident via hash chain,
    automatic rotation at MAX_EVENTS, detailed event records.
    The PIN itself is never logged — only events about it.
*/
package com.exteragram.messenger.utils

import android.util.JsonReader
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import java.io.File
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

object MoGramSecurityLog {

    // Event types
    const val TYPE_UNLOCK_OK = "unlock_ok"
    const val TYPE_UNLOCK_FAIL = "unlock_fail"
    const val TYPE_PIN_SET = "pin_set"
    const val TYPE_PIN_CHANGED = "pin_changed"
    const val TYPE_CHAT_HIDDEN = "chat_hidden"
    const val TYPE_CHAT_UNHIDDEN = "chat_unhidden"
    const val TYPE_CHAT_LOCKED = "chat_locked"
    const val TYPE_CHAT_UNLOCKED = "chat_unlocked"
    const val TYPE_SECRET_REVEALED = "hidden_revealed"
    const val TYPE_SECRET_CONCEALED = "hidden_concealed"
    const val TYPE_NEW_SESSION = "new_session"
    const val TYPE_SESSION_KILLED = "session_killed"
    const val TYPE_SESSIONS_RESET = "sessions_reset"
    const val TYPE_PROTECTION_ON = "protection_enabled"
    const val TYPE_PROTECTION_OFF = "protection_disabled"
    const val TYPE_LOG_CLEARED = "log_cleared"
    const val TYPE_TAMPER = "tamper_detected"

    const val MAX_EVENTS = 5000

    class Entry(
        @JvmField val ts: Long,
        @JvmField val account: Int,
        @JvmField val type: String,
        @JvmField val details: String,
        @JvmField val hash: String
    )

    private val io = Executors.newSingleThreadExecutor()
    private val lock = Any()

    private fun logFile(): File {
        val dir = File(ApplicationLoader.applicationContext.filesDir, "mogram_security")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "security_log.jsonl")
    }

    private fun sha(s: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    /** Append one event. Safe from any thread; IO happens on the log thread. */
    @JvmStatic
    fun log(account: Int, type: String, details: String) {
        io.execute {
            try {
                synchronized(lock) {
                    val f = logFile()
                    val prev = lastHash(f)
                    val ts = System.currentTimeMillis()
                    val hash = sha("$prev|$ts|$account|$type|$details")
                    val line = buildString {
                        append("{\"ts\":").append(ts)
                        append(",\"account\":").append(account)
                        append(",\"type\":\"").append(escape(type)).append('"')
                        append(",\"details\":\"").append(escape(details)).append('"')
                        append(",\"hash\":\"").append(hash).append("\"}")
                    }
                    synchronizedRotatedAppend(f, line)
                }
            } catch (t: Throwable) {
                FileLog.e(t)
            }
        }
    }

    private fun lastHash(f: File): String {
        if (!f.exists()) return "GENESIS"
        val last = f.useLines { it.lastOrNull() } ?: return "GENESIS"
        return Regex("\"hash\":\"([0-9a-f]{64})\"").find(last)?.groupValues?.get(1) ?: "GENESIS"
    }

    private fun synchronizedRotatedAppend(f: File, line: String) {
        // Rotation: if file has MAX_EVENTS lines, keep the last MAX_EVENTS - 1 and append.
        val count = if (f.exists()) f.useLines { it.count() } else 0
        if (count >= MAX_EVENTS) {
            val keep = ArrayList<String>(MAX_EVENTS)
            f.useLines { lines -> lines.drop(count - (MAX_EVENTS - 1)).forEach { keep.add(it) } }
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.bufferedWriter().use { w -> keep.forEach { w.write(it); w.newLine() } }
            tmp.renameTo(f)
        }
        f.appendText(line + "\n")
    }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", "")

    /** Reads events (newest first). [limit] <= 0 = all. */
    @JvmStatic
    fun read(limit: Int = 0): List<Entry> {
        return try {
            synchronized(lock) {
                val f = logFile()
                if (!f.exists()) return emptyList()
                val lines = f.readLines().filter { it.isNotBlank() }
                val picked = if (limit in 1..lines.size) lines.takeLast(limit) else lines
                picked.asReversed().mapNotNull { line ->
                    try {
                        parse(line)
                    } catch (t: Throwable) {
                        null
                    }
                }
            }
        } catch (t: Throwable) {
            FileLog.e(t)
            emptyList()
        }
    }

    private fun parse(line: String): Entry? {
        val reader = JsonReader(StringReader(line))
        var ts = 0L; var account = 0; var type = ""; var details = ""; var hash = ""
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "ts" -> ts = reader.nextLong()
                "account" -> account = reader.nextInt()
                "type" -> type = reader.nextString()
                "details" -> details = reader.nextString()
                "hash" -> hash = reader.nextString()
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return Entry(ts, account, type, details, hash)
    }

    /** Verifies the hash chain. Returns true if the log was never modified/deleted in the middle. */
    @JvmStatic
    fun verifyChain(): Boolean {
        return try {
            synchronized(lock) {
                val f = logFile()
                if (!f.exists()) return true
                var prev = "GENESIS"
                f.useLines { lines ->
                    for (line in lines) {
                        if (line.isBlank()) continue
                        val e = parse(line) ?: return false
                        val expected = sha("$prev|${e.ts}|${e.account}|${e.type}|${e.details}")
                        if (expected != e.hash) return false
                        prev = e.hash
                    }
                }
                true
            }
        } catch (t: Throwable) {
            FileLog.e(t)
            false
        }
    }

    /** Clears the log and records the clearing as the first new event. */
    @JvmStatic
    fun clear(account: Int) {
        io.execute {
            try {
                synchronized(lock) {
                    logFile().delete()
                }
                log(account, TYPE_LOG_CLEARED, "Security log cleared by user")
            } catch (t: Throwable) {
                FileLog.e(t)
            }
        }
    }

    /** Exports the whole log to a shareable file in the app's external files dir. */
    @JvmStatic
    fun exportFile(): File? {
        return try {
            synchronized(lock) {
                val f = logFile()
                if (!f.exists()) return null
                val out = File(
                    ApplicationLoader.applicationContext.getExternalFilesDir(null) ?: return null,
                    "mogram_security_log_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".txt"
                )
                val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                out.bufferedWriter().use { w ->
                    w.appendLine("MoGram PRO — Security log export")
                    w.appendLine("Chain verified: " + verifyChainSync())
                    w.appendLine()
                    f.forEachLine { line ->
                        try {
                            val e = parse(line)!!
                            w.appendLine(df.format(Date(e.ts)) + " | acc " + e.account + " | " + e.type + " | " + e.details)
                        } catch (_: Throwable) {}
                    }
                }
                out
            }
        } catch (t: Throwable) {
            FileLog.e(t)
            null
        }
    }

    private fun verifyChainSync(): Boolean = try {
        synchronized(lock) { verifyChainLocked() }
    } catch (t: Throwable) { false }

    private fun verifyChainLocked(): Boolean {
        val f = logFile()
        if (!f.exists()) return true
        var prev = "GENESIS"
        f.forEachLine { line ->
            if (line.isBlank()) return@forEachLine
            val e = parse(line) ?: throw IllegalStateException("corrupt")
            val expected = sha("$prev|${e.ts}|${e.account}|${e.type}|${e.details}")
            if (expected != e.hash) throw IllegalStateException("tampered")
            prev = e.hash
        }
        return true
    }
}
