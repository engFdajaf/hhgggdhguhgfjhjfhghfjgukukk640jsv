package com.exteragram.messenger.utils

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ContactsController
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.Vector
import org.telegram.ui.ActionBar.BaseFragment
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * MoGram PRO: universal session import (login by token is handled in LoginActivity).
 * Supports:
 *  - Telethon StringSession ("1"/"2" + base64url(dc_id, ip, port, auth_key))
 *  - GramJS StringSession (key-first layout)
 *  - Pyrogram session string (base64url(dc_id, test_mode, auth_key, user_id, is_bot))
 *  - Telethon/Pyrogram/GramJS .session SQLite files
 *  - JSON session files (flexible key names, base64 or hex keys)
 *  - ZIP archives containing any of the above, including whole tdata folders
 *  - Telegram Desktop tdata folders (no password + password protected),
 *    key_datas + D877F783D5D3EF8C parsing with PBKDF2-SHA512 local key and AES-IGE
 *
 * Login works by installing the imported auth key directly into the network layer
 * for the session's datacenter, then verifying with users.getUsers.
 */
object MoGramSessionImport {

    interface LoginCallback {
        fun onResult(result: Int, account: Int, info: String?)
    }

    /** Callback for batch (multi-session) imports, e.g. a ZIP with many .session files. */
    interface BatchLoginCallback {
        fun onProgress(done: Int, total: Int, ok: Boolean, info: String?)
        fun onFinished(imported: Int, failed: Int, passwordNeeded: Boolean, lastAccount: Int, lastInfo: String?)
    }

    const val RESULT_OK = 0
    const val RESULT_BAD_FORMAT = 1
    const val RESULT_NO_FREE_SLOT = 2
    const val RESULT_KEY_REJECTED = 3
    const val RESULT_ERROR = 4
    const val RESULT_PASSWORD_NEEDED = 5

    class Parsed(
        val dcId: Int,
        val authKey: ByteArray,
        val address: String?,
        val port: Int,
        val userId: Long,
        val isBot: Boolean
    )

    // ========================================================================
    // Parsing: entry points
    // ========================================================================

    private fun b64decode(s: String): ByteArray? {
        return try {
            Base64.decode(s, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        } catch (t: Throwable) {
            try {
                Base64.decode(s, Base64.DEFAULT)
            } catch (t2: Throwable) {
                null
            }
        }
    }

    private fun plausiblePort(p: Int): Boolean = p in 1..65535 && p != 0

    private fun knownTelegramPort(p: Int): Boolean =
        p == 443 || p == 80 || p == 88 || p == 5222 || p == 2048 || p == 447 || p == 8080

    private fun formatIp(b: ByteArray, offset: Int, len: Int): String {
        return if (len == 16) {
            val sb = StringBuilder()
            for (g in 0 until 8) {
                if (g > 0) sb.append(':')
                sb.append(Integer.toHexString(((b[offset + g * 2].toInt() and 0xFF) shl 8) or (b[offset + g * 2 + 1].toInt() and 0xFF)))
            }
            sb.toString()
        } else {
            buildString {
                for (i in 0 until len) {
                    if (i > 0) append('.')
                    append(b[offset + i].toInt() and 0xFF)
                }
            }
        }
    }

    /** Only apply addresses exported with the session when they are routable —
     *  loopback/private/proxy leftovers would stall the connection. */
    private fun plausibleAddress(addr: String?): Boolean {
        if (addr.isNullOrEmpty()) return false
        val a = addr.trim()
        if (a.isEmpty() || a == "::1" || a.equals("localhost", true)) return false
        if (a.startsWith("127.") || a.startsWith("10.") || a.startsWith("192.168.") || a.startsWith("169.254.") || a.startsWith("0.")) return false
        if (a.startsWith("172.")) {
            val second = a.split(".").getOrNull(1)?.toIntOrNull()
            if (second != null && second in 16..31) return false
        }
        return true
    }

    /** Parse a Telethon / GramJS / Pyrogram session string. */
    @JvmStatic
    fun parseString(input: String): Parsed? {
        var raw = input.trim().removePrefix("\uFEFF").trim()
        if (raw.isEmpty()) return null
        raw = raw.replace("\\s+".toRegex(), "")
        raw = raw.trim('"', '\'', '`')

        // Telethon & GramJS prefix the payload with a version character.
        var payload: ByteArray? = null
        var prefixed = false
        if (raw.isNotEmpty() && (raw[0] == '1' || raw[0] == '2')) {
            val inner = b64decode(raw.substring(1))
            if (inner != null && (inner.size == 263 || inner.size == 275)) {
                payload = inner
                prefixed = true
            }
        }
        if (payload == null) {
            val whole = b64decode(raw)
            if (whole != null && (whole.size == 263 || whole.size == 275)) {
                payload = whole
            }
        }
        if (payload == null && raw.length >= 340) {
            // Lenient scan: the string may be surrounded by junk ("Session: 1AQA...").
            val matches = Regex("[A-Za-z0-9+/_=-]{340,}").findAll(raw)
            for (m in matches) {
                val candidate = m.value
                val inner = b64decode(candidate)
                if (inner != null && (inner.size == 263 || inner.size == 275)) {
                    payload = inner
                    break
                }
                if (candidate.isNotEmpty() && (candidate[0] == '1' || candidate[0] == '2')) {
                    val inner2 = b64decode(candidate.substring(1))
                    if (inner2 != null && (inner2.size == 263 || inner2.size == 275)) {
                        payload = inner2
                        break
                    }
                }
            }
        }
        if (payload == null) return null

        val p = payload
        val n = p.size
        val ipLen = if (n == 275) 16 else 4
        val key = ByteArray(256)

        if (!prefixed && n == 263) {
            // could be Pyrogram: dc(1) + test_mode(1) + key(256) + user_id(4) + is_bot(1)
            val testMode = p[1].toInt()
            if (testMode == 0 || testMode == 1) {
                System.arraycopy(p, 2, key, 0, 256)
                var userId = 0L
                for (i in 0 until 4) userId = (userId shl 8) or (p[258 + i].toLong() and 0xFF)
                val dcId = p[0].toInt() and 0xFF
                if (dcId in 1..5) {
                    return Parsed(dcId, key, null, 443, userId, p[262] == 1.toByte())
                }
            }
        }

        // Telethon (dc first) and GramJS (key first) share the same payload length, and the
        // discriminator byte of either layout is key material for the other — a random key
        // byte in 1..5 would fake a dc id and yield a shifted, dead auth key. Require a real
        // Telegram port in the strict pass; fall back to the loose checks only if neither
        // layout matches strictly.
        fun telethon(strict: Boolean): Parsed? {
            val dcId = p[0].toInt() and 0xFF
            if (dcId !in 1..5) return null
            val port = ((p[1 + ipLen].toInt() and 0xFF) shl 8) or (p[2 + ipLen].toInt() and 0xFF)
            if (!plausiblePort(port) || (strict && !knownTelegramPort(port))) return null
            System.arraycopy(p, 3 + ipLen, key, 0, 256)
            return Parsed(dcId, key, formatIp(p, 1, ipLen), port, 0, false)
        }
        fun gramjs(strict: Boolean): Parsed? {
            val dcId = p[256].toInt() and 0xFF
            if (dcId !in 1..5) return null
            val port = ((p[257].toInt() and 0xFF) shl 8) or (p[258].toInt() and 0xFF)
            if (!plausiblePort(port) || (strict && !knownTelegramPort(port))) return null
            System.arraycopy(p, 0, key, 0, 256)
            return Parsed(dcId, key, formatIp(p, 259, ipLen), port, 0, false)
        }

        telethon(true)?.let { return it }
        gramjs(true)?.let { return it }
        telethon(false)?.let { return it }
        return gramjs(false)
    }

    /** Import from a content URI (file of any supported type). Runs on a background thread. */
    @JvmStatic
    fun importUri(fragment: BaseFragment?, uri: Uri, tdataPassword: String?, onResult: LoginCallback) {
        Thread {
            var parsed: Parsed? = null
            var passwordNeeded = false
            try {
                val context = ApplicationLoader.applicationContext
                val input: InputStream? = context.contentResolver.openInputStream(uri)
                if (input != null) {
                    val buffered = java.io.BufferedInputStream(input, 128 * 1024)
                    val pushback = java.io.PushbackInputStream(buffered, 8)
                    val head = ByteArray(4)
                    val headRead = pushback.read(head, 0, 4)
                    if (headRead == 4 && isZip(head)) {
                        pushback.unread(head, 0, headRead)
                        // Copy to a temp file so ZipFile can use the ZIP central directory:
                        // candidate entries are found by name/size WITHOUT inflating anything,
                        // so multi-hundred-MB archives parse in well under a second.
                        val cacheDir = File(context.cacheDir, "mogram_session_import")
                        if (!cacheDir.exists()) cacheDir.mkdirs()
                        val temp = File(cacheDir, "import_" + System.currentTimeMillis() + "_" + (0..999).random() + ".zip")
                        try {
                            FileOutputStream(temp).use { out ->
                                pushback.copyTo(out, 256 * 1024)
                            }
                            val res = parseZipFile(context, temp)
                            if (res != null) {
                                if (res.passwordNeeded) passwordNeeded = true else parsed = res.parsed
                            }
                        } finally {
                            pushback.close()
                            temp.delete()
                        }
                    } else {
                        pushback.unread(head, 0, maxOf(0, headRead))
                        val bytes = readAll(pushback, 64 * 1024 * 1024)
                        pushback.close()
                        if (bytes != null) {
                            val res = parseBytes(context, bytes, guessName(uri))
                            if (res != null) {
                                if (res.passwordNeeded) {
                                    passwordNeeded = true
                                } else {
                                    parsed = res.parsed
                                }
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                FileLog.e(t)
            }
            val finalParsed = parsed
            val finalPasswordNeeded = passwordNeeded
            AndroidUtilities.runOnUIThread {
                if (finalPasswordNeeded) {
                    onResult.onResult(RESULT_PASSWORD_NEEDED, -1, null)
                } else if (finalParsed == null) {
                    onResult.onResult(RESULT_BAD_FORMAT, -1, null)
                } else {
                    login(fragment, finalParsed, onResult)
                }
            }
        }.start()
    }

    /**
     * Batch import: parses EVERY session in the picked file (ZIP with many .session
     * files / strings / tdata folders, or a single session file) and logs each one
     * into a free account slot, sequentially. Reports progress after each session.
     */
    @JvmStatic
    fun importUriBatch(fragment: BaseFragment?, uri: Uri, tdataPassword: String?, callback: BatchLoginCallback) {
        Thread {
            var sessions: List<Parsed> = emptyList()
            var passwordNeeded = false
            try {
                val context = ApplicationLoader.applicationContext
                val input: InputStream? = context.contentResolver.openInputStream(uri)
                if (input != null) {
                    val buffered = java.io.BufferedInputStream(input, 128 * 1024)
                    val pushback = java.io.PushbackInputStream(buffered, 8)
                    val head = ByteArray(4)
                    val headRead = pushback.read(head, 0, 4)
                    if (headRead == 4 && isZip(head)) {
                        pushback.unread(head, 0, headRead)
                        val cacheDir = File(context.cacheDir, "mogram_session_import")
                        if (!cacheDir.exists()) cacheDir.mkdirs()
                        val temp = File(cacheDir, "import_" + System.currentTimeMillis() + "_" + (0..999).random() + ".zip")
                        try {
                            FileOutputStream(temp).use { out ->
                                pushback.copyTo(out, 256 * 1024)
                            }
                            val (list, pwd) = parseZipFileAll(context, temp)
                            sessions = list
                            passwordNeeded = pwd
                        } finally {
                            pushback.close()
                            temp.delete()
                        }
                    } else {
                        pushback.unread(head, 0, maxOf(0, headRead))
                        val bytes = readAll(pushback, 64 * 1024 * 1024)
                        pushback.close()
                        if (bytes != null) {
                            val res = parseBytes(context, bytes, guessName(uri))
                            if (res != null) {
                                if (res.passwordNeeded) {
                                    passwordNeeded = true
                                } else if (res.parsed != null) {
                                    sessions = arrayListOf(res.parsed)
                                }
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                FileLog.e(t)
            }
            if (sessions.isEmpty()) {
                AndroidUtilities.runOnUIThread { callback.onFinished(0, 0, passwordNeeded, -1, null) }
                return@Thread
            }
            val total = sessions.size
            val ok = BooleanArray(total)
            var lastAccount = -1
            var lastInfo: String? = null
            fun loginAt(index: Int) {
                if (index >= total) {
                    val imported = ok.count { it }
                    AndroidUtilities.runOnUIThread { callback.onFinished(imported, total - imported, false, lastAccount, lastInfo) }
                    return
                }
                login(fragment, sessions[index], object : LoginCallback {
                    override fun onResult(result: Int, account: Int, info: String?) {
                        val success = result == RESULT_OK
                        ok[index] = success
                        if (success) {
                            lastAccount = account
                            lastInfo = info
                        } else if (info != null) {
                            lastInfo = info
                        }
                        AndroidUtilities.runOnUIThread { callback.onProgress(index + 1, total, success, info) }
                        loginAt(index + 1)
                    }
                })
            }
            loginAt(0)
        }.start()
    }

    /** Legacy entry: parse a picked file synchronously (kept for compatibility). */
    @JvmStatic
    fun parseFile(context: Context, uri: Uri): Parsed? {
        return try {
            val input: InputStream = context.contentResolver.openInputStream(uri) ?: return null
            val bytes = readAll(input, 64 * 1024 * 1024) ?: return null
            input.close()
            parseBytes(context, bytes, guessName(uri))?.parsed
        } catch (t: Throwable) {
            FileLog.e(t)
            null
        }
    }

    private fun guessName(uri: Uri): String {
        return try {
            val s = uri.toString()
            val idx = s.lastIndexOf('/')
            if (idx >= 0) s.substring(idx + 1) else s
        } catch (t: Throwable) {
            ""
        }
    }

    private fun readAll(input: InputStream, limit: Int): ByteArray? {
        return try {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                total += r
                if (total > limit) return null
                out.write(buf, 0, r)
            }
            out.toByteArray()
        } catch (t: Throwable) {
            FileLog.e(t)
            null
        }
    }

    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
                (bytes[2] == 3.toByte() || bytes[2] == 5.toByte() || bytes[2] == 7.toByte())

    private fun looksTextual(bytes: ByteArray): Boolean {
        val n = minOf(bytes.size, 512)
        if (n == 0) return false
        for (i in 0 until n) {
            val b = bytes[i].toInt() and 0xFF
            if (b < 9 || (b in 14..31)) return false
        }
        return true
    }

    /** Result of parsing arbitrary bytes: either a session, or a tdata that needs a password. */
    class ParseResult(val parsed: Parsed?, val passwordNeeded: Boolean)

    /**
     * Universal parser: ZIP archives, SQLite .session files, JSON session files,
     * session strings and Telegram Desktop tdata blobs/folders.
     */
    @JvmStatic
    fun parseBytes(context: Context, bytes: ByteArray, name: String): ParseResult? {
        if (bytes.isEmpty()) return null
        // 1) ZIP archive: scan entries for sessions, JSON, strings, nested tdata folders
        if (isZip(bytes)) {
            val zipResult = parseZip(context, bytes)
            if (zipResult != null) return zipResult
        }
        // 2) SQLite session file (.session / .session-journal content or any sqlite)
        if (bytes.size > 100 && bytes[0] == 'S'.code.toByte() && bytes[1] == 'Q'.code.toByte() && bytes[2] == 'L'.code.toByte()) {
            val parsed = parseSessionDbBytes(context, bytes)
            if (parsed != null) return ParseResult(parsed, false)
        }
        // 3) Text: session string or JSON
        if (looksTextual(bytes)) {
            val text = String(bytes, Charsets.UTF_8).trim()
            val fromString = parseString(text)
            if (fromString != null) return ParseResult(fromString, false)
            val fromJson = parseJson(bytes)
            if (fromJson != null) return ParseResult(fromJson, false)
            // multiline text: maybe a string surrounded by junk
            for (line in text.split("\n")) {
                val parsed = parseString(line.trim())
                if (parsed != null) return ParseResult(parsed, false)
            }
        }
        // 4) raw tdata file content (single file) — needs both key_datas and account file, so
        //    single raw files only work inside ZIPs; here just fail.
        return null
    }

    // ========================================================================
    // Parsing: ZIP archives
    // ========================================================================

    private fun isTdataFileName(base: String): Boolean =
        base.startsWith("D877F783D5D3EF8C") || base.startsWith("key_datas") || base.startsWith("key_data")

    /**
     * Central-directory ZIP scan: entry names/sizes come from the directory without
     * decompressing anything, and only candidate entries are inflated. This is what
     * makes big tdata ZIPs (with photos/videos inside) parse almost instantly.
     */
    private fun parseZipFile(context: Context, file: File): ParseResult? {
        val (sessions, passwordNeeded) = parseZipFileAll(context, file)
        if (sessions.isNotEmpty()) return ParseResult(sessions[0], false)
        if (passwordNeeded) return ParseResult(null, true)
        return null
    }

    /** Collects EVERY parseable session in the archive (batch import), not just the first. */
    private fun parseZipFileAll(context: Context, file: File): Pair<ArrayList<Parsed>, Boolean> {
        val sessions = ArrayList<Parsed>()
        val tdataFiles = HashMap<String, ByteArray>()
        try {
            java.util.zip.ZipFile(file).use { zf ->
                val entries = zf.entries()
                var scanned = 0
                while (entries.hasMoreElements() && scanned < 2000) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val base = entry.name.substringAfterLast('/')
                    val tdataNamed = isTdataFileName(base)
                    val sessionNamed = base.endsWith(".session") || base.endsWith(".session-journal") || base.endsWith(".json")
                    val size = entry.size
                    if (!tdataNamed && !sessionNamed && size > 4L * 1024 * 1024) continue
                    if (size > 64L * 1024 * 1024) continue
                    scanned++
                    val maxRead = if (tdataNamed) 16 * 1024 * 1024 else 32 * 1024 * 1024
                    zf.getInputStream(entry).use { ins ->
                        val content = readAll(ins, maxRead) ?: return@use
                        if (tdataNamed) {
                            tdataFiles[base] = content
                        } else if (content.size > 100 && content[0] == 'S'.code.toByte() && content[1] == 'Q'.code.toByte() && content[2] == 'L'.code.toByte()) {
                            parseSessionDbBytes(context, content)?.let { sessions.add(it) }
                        } else if (looksTextual(content)) {
                            val text = String(content, Charsets.UTF_8).trim()
                            var parsed = parseString(text)
                            if (parsed == null) parsed = parseJson(content)
                            if (parsed != null) {
                                sessions.add(parsed)
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            FileLog.e(t)
        }
        if (sessions.isEmpty() && (tdataFiles.containsKey("key_datas") || tdataFiles.keys.any { it.startsWith("key_data") })) {
            val tdata = parseTdata(tdataFiles, null)
            if (tdata != null && tdata.first != null) {
                sessions.add(tdata.first!!)
                return Pair(sessions, false)
            }
            if (tdata != null && tdata.second) {
                return Pair(sessions, true)
            }
        }
        return Pair(dedupeSessions(sessions), false)
    }

    /**
     * Streaming ZIP scanner: same detection rules but reads entries sequentially
     * (used when the archive is already fully in memory).
     */
    private fun parseZipStream(context: Context, input: InputStream): ParseResult? {
        val (sessions, passwordNeeded) = parseZipStreamAll(context, input)
        if (sessions.isNotEmpty()) return ParseResult(sessions[0], false)
        if (passwordNeeded) return ParseResult(null, true)
        return null
    }

    /** Streaming variant of parseZipFileAll: collects every parseable session. */
    private fun parseZipStreamAll(context: Context, input: InputStream): Pair<ArrayList<Parsed>, Boolean> {
        val sessions = ArrayList<Parsed>()
        val tdataFiles = HashMap<String, ByteArray>()
        try {
            val zis = ZipInputStream(input)
            var entry: ZipEntry? = zis.nextEntry
            var scanned = 0
            while (entry != null && scanned < 800) {
                if (!entry.isDirectory) {
                    val base = entry.name.substringAfterLast('/')
                    val declaredSize = entry.size
                    val tdataNamed = isTdataFileName(base)
                    val sessionNamed = base.endsWith(".session") || base.endsWith(".session-journal") || base.endsWith(".json")
                    if (declaredSize > 32L * 1024 * 1024 && !tdataNamed) {
                        zis.closeEntry()
                        entry = zis.nextEntry
                        continue
                    }
                    val maxRead = when {
                        tdataNamed -> 16 * 1024 * 1024
                        sessionNamed -> 32 * 1024 * 1024
                        else -> 4 * 1024 * 1024
                    }
                    val content = readAll(zis, maxRead)
                    if (content != null) {
                        scanned++
                        if (tdataNamed) {
                            tdataFiles[base] = content
                        } else if (sessionNamed || base.endsWith(".txt") || base.endsWith(".log")) {
                            if (content.size > 100 && content[0] == 'S'.code.toByte() && content[1] == 'Q'.code.toByte() && content[2] == 'L'.code.toByte()) {
                                parseSessionDbBytes(context, content)?.let { sessions.add(it) }
                            } else if (looksTextual(content)) {
                                val text = String(content, Charsets.UTF_8).trim()
                                var parsed = parseString(text)
                                if (parsed == null) parsed = parseJson(content)
                                if (parsed != null) {
                                    sessions.add(parsed)
                                }
                            }
                        } else if (content.size > 100 && content[0] == 'S'.code.toByte() && content[1] == 'Q'.code.toByte() && content[2] == 'L'.code.toByte()) {
                            parseSessionDbBytes(context, content)?.let { sessions.add(it) }
                        } else if (looksTextual(content) && content.size < 2 * 1024 * 1024) {
                            val text = String(content, Charsets.UTF_8).trim()
                            var parsed = parseString(text)
                            if (parsed == null) parsed = parseJson(content)
                            if (parsed != null) {
                                sessions.add(parsed)
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
            zis.close()
        } catch (t: Throwable) {
            FileLog.e(t)
        }
        if (sessions.isEmpty() && (tdataFiles.containsKey("key_datas") || tdataFiles.keys.any { it.startsWith("key_data") })) {
            val tdata = parseTdata(tdataFiles, null)
            if (tdata != null && tdata.first != null) {
                sessions.add(tdata.first!!)
                return Pair(sessions, false)
            }
            if (tdata != null && tdata.second) {
                return Pair(sessions, true)
            }
        }
        return Pair(dedupeSessions(sessions), false)
    }

    /** Removes sessions whose auth key (per DC) already appeared earlier in the list. */
    private fun dedupeSessions(sessions: ArrayList<Parsed>): ArrayList<Parsed> {
        if (sessions.size <= 1) return sessions
        val seen = HashSet<Int>()
        val out = ArrayList<Parsed>()
        for (s in sessions) {
            val fingerprint = (s.dcId * 1000003) xor s.authKey.contentHashCode()
            if (seen.add(fingerprint)) {
                out.add(s)
            }
        }
        return out
    }

    private fun parseZip(context: Context, bytes: ByteArray): ParseResult? = parseZipStream(context, ByteArrayInputStream(bytes))

    // ========================================================================
    // Parsing: JSON session files
    // ========================================================================

    private fun jsonGet(o: JSONObject, vararg names: String): Any? {
        for (n in names) {
            if (o.has(n) && !o.isNull(n)) return o.get(n)
        }
        return null
    }

    private fun decodeKeyValue(v: Any?): ByteArray? {
        if (v !is String) return null
        val s = v.trim().removePrefix("0x").replace(Regex("\\s+"), "")
        if (s.isEmpty()) return null
        // hex?
        if (s.matches(Regex("^[0-9a-fA-F]+$")) && s.length % 2 == 0 && s.length >= 512) {
            return try {
                val out = ByteArray(s.length / 2)
                for (i in out.indices) out[i] = s.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                out
            } catch (t: Throwable) { null }
        }
        val fromB64 = b64decode(s) ?: return null
        if (fromB64.size != 256) {
            // maybe base64 without padding variants already handled; also try standard
            return try {
                Base64.decode(s, Base64.NO_WRAP)
            } catch (t: Throwable) { fromB64.takeIf { it.size == 256 } }
        }
        return fromB64
    }

    /** Parse a JSON session file with flexible key names. */
    @JvmStatic
    fun parseJson(bytes: ByteArray): Parsed? {
        return try {
            val text = String(bytes, Charsets.UTF_8).trim()
            if (text.isEmpty() || (text[0] != '{' && text[0] != '[')) return null
            var obj = JSONObject(text)
            // unwrap common containers: {"session": {...}} / {"result": {...}} / {"data": {...}}
            for (wrap in arrayOf("session", "result", "data", "value")) {
                val inner = obj.optJSONObject(wrap)
                if (inner != null && jsonGet(inner, "dc_id", "dc", "dcId", "datacenter_id") != null) {
                    obj = inner
                    break
                }
            }
            val dcAny = jsonGet(obj, "dc_id", "dc", "dcId", "datacenter_id", "datacenterId", "datacenter")
            if (dcAny == null) {
                // Some exports embed the session string instead of structured fields.
                for (name in arrayOf("session", "session_string", "stringSession", "StringSession", "value")) {
                    val v = obj.opt(name)
                    if (v is String) {
                        parseString(v)?.let { return it }
                    }
                }
                return null
            }
            val dcId = (dcAny.toString().toDoubleOrNull() ?: return null).toInt()
            if (dcId !in 1..5) return null
            val key = decodeKeyValue(jsonGet(obj, "auth_key", "authKey", "auth_key_b64", "key", "session_key")) ?: return null
            if (key.size != 256) return null
            var address: String? = null
            val addrAny = jsonGet(obj, "server_address", "serverAddress", "address", "ip", "host")
            if (addrAny is String && addrAny.isNotBlank()) address = addrAny.trim()
            var port = 443
            val portAny = jsonGet(obj, "port")
            if (portAny != null) {
                val p = portAny.toString().toDoubleOrNull()
                if (p != null && plausiblePort(p.toInt())) port = p.toInt()
            }
            var userId = 0L
            val userIdAny = jsonGet(obj, "user_id", "userId", "uid")
            if (userIdAny != null) userId = userIdAny.toString().toDoubleOrNull()?.toLong() ?: 0L
            var isBot = false
            val botAny = jsonGet(obj, "is_bot", "isBot", "bot")
            if (botAny is Boolean) isBot = botAny
            else if (botAny != null) isBot = botAny.toString() == "1" || botAny.toString().equals("true", true)
            Parsed(dcId, key, address, port, userId, isBot)
        } catch (t: Throwable) {
            null
        }
    }

    // ========================================================================
    // Parsing: SQLite .session files (Telethon / Pyrogram / GramJS)
    // ========================================================================

    private fun parseSessionDbBytes(context: Context, bytes: ByteArray): Parsed? {
        var temp: File? = null
        try {
            val cacheDir = File(context.getCacheDir(), "mogram_session_import")
            if (!cacheDir.exists()) cacheDir.mkdirs()
            temp = File(cacheDir, "import_" + System.currentTimeMillis() + "_" + (0..999).random() + ".session")
            val out = FileOutputStream(temp)
            out.write(bytes)
            out.close()
            return parseSessionDbFile(temp)
        } catch (t: Throwable) {
            FileLog.e(t)
            return null
        } finally {
            if (temp != null && temp.exists()) temp.delete()
        }
    }

    /** Parse a Telethon / Pyrogram / GramJS .session SQLite file. */
    @JvmStatic
    fun parseSessionDbFile(file: File): Parsed? {
        try {
            val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            try {
                val tables = ArrayList<String>()
                val cur = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null)
                cur.use { c ->
                    while (c.moveToNext()) tables.add(c.getString(0))
                }
                val tableName = tables.firstOrNull { it.equals("sessions", ignoreCase = true) || it.equals("Session", ignoreCase = true) } ?: return null
                var dcId = -1
                var address: String? = null
                var port = 443
                var key: ByteArray? = null
                var userId = 0L
                var isBot = false
                val c2 = db.query(tableName, null, null, null, null, null, null)
                c2.use { c ->
                    if (!c.moveToFirst()) return null
                    val iDc = firstColumn(c, "dc_id", "dcId", "dc")
                    val iAddr = firstColumn(c, "server_address", "serverAddress", "server", "ip", "address")
                    val iPort = firstColumn(c, "port")
                    val iKey = firstColumn(c, "auth_key", "authKey", "key")
                    val iUserId = firstColumn(c, "user_id", "userId")
                    val iBot = firstColumn(c, "is_bot", "isBot", "bot")
                    if (iDc < 0 || iKey < 0) return null
                    dcId = c.getInt(iDc)
                    if (iAddr >= 0) address = c.getString(iAddr)
                    if (iPort >= 0) port = c.getInt(iPort)
                    key = c.getBlob(iKey)
                    if (iUserId >= 0) userId = c.getLong(iUserId)
                    if (iBot >= 0) isBot = c.getInt(iBot) != 0
                }
                if (dcId !in 1..5) return null
                if (key == null || key!!.size != 256) return null
                if (port <= 0) port = 443
                return Parsed(dcId, key!!, address, port, userId, isBot)
            } finally {
                db.close()
            }
        } catch (t: Throwable) {
            FileLog.e(t)
            return null
        }
    }

    private fun firstColumn(c: android.database.Cursor, vararg names: String): Int {
        for (n in names) {
            val i = c.getColumnIndex(n)
            if (i >= 0) return i
        }
        return -1
    }

    // ========================================================================
    // Parsing: Telegram Desktop tdata folder (SAF directory tree)
    // ========================================================================

    /**
     * Import a Telegram Desktop "tdata" folder picked with ACTION_OPEN_DOCUMENT_TREE.
     * Walks the tree collecting key_datas / D877F783D5D3EF8C* files, then parses them.
     */
    @JvmStatic
    fun importTdataFolder(fragment: BaseFragment?, treeUri: Uri, tdataPassword: String?, onResult: LoginCallback) {
        Thread {
            var parsed: Parsed? = null
            var passwordNeeded = false
            try {
                val context = ApplicationLoader.applicationContext
                val files = HashMap<String, ByteArray>()
                collectTdataFiles(context, treeUri, treeUri, files, 0)
                if (files.isNotEmpty()) {
                    val tdata = parseTdata(files, tdataPassword)
                    if (tdata.first != null) {
                        parsed = tdata.first
                    } else if (tdata.second) {
                        passwordNeeded = true
                    }
                }
            } catch (t: Throwable) {
                FileLog.e(t)
            }
            val finalParsed = parsed
            val finalPasswordNeeded = passwordNeeded
            AndroidUtilities.runOnUIThread {
                if (finalPasswordNeeded) {
                    onResult.onResult(RESULT_PASSWORD_NEEDED, -1, null)
                } else if (finalParsed == null) {
                    onResult.onResult(RESULT_BAD_FORMAT, -1, null)
                } else {
                    login(fragment, finalParsed, onResult)
                }
            }
        }.start()
    }

    private fun collectTdataFiles(context: Context, treeUri: Uri, docUri: Uri, out: HashMap<String, ByteArray>, depth: Int) {
        if (depth > 4 || out.size > 64) return
        val resolver = context.contentResolver
        val childrenUri = try {
            android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
                docUri, android.provider.DocumentsContract.getDocumentId(docUri))
        } catch (t: Throwable) {
            return
        }
        try {
            val projection = arrayOf(
                android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            resolver.query(childrenUri, projection, null, null, null)?.use { c ->
                while (c.moveToNext() && out.size <= 64) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2)
                    val child = try {
                        android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                    } catch (t: Throwable) {
                        continue
                    }
                    if (mime == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) {
                        collectTdataFiles(context, treeUri, child, out, depth + 1)
                    } else if (isTdataFileName(name)) {
                        try {
                            resolver.openInputStream(child)?.use { ins ->
                                val content = readAll(ins, 16 * 1024 * 1024)
                                if (content != null) {
                                    out[name.substringAfterLast('/')] = content
                                }
                            }
                        } catch (t: Throwable) {
                            FileLog.e(t)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            FileLog.e(t)
        }
    }

    // ========================================================================
    // Parsing: Telegram Desktop tdata (validated against opentele/tdesktop format)
    // ========================================================================

    private val TDF_MAGIC = byteArrayOf('T'.code.toByte(), 'D'.code.toByte(), 'F'.code.toByte(), '$'.code.toByte())
    private val MTP_AUTH_BLOCK_ID = 75
    private val WIDE_IDS_TAG = -0x1L // 0xFFFFFFFFFFFFFFFF

    private fun sha1(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-1").digest(b)
    private fun sha512(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-512").digest(b)

    /** tdesktop CreateLocalKey: PBKDF2-HMAC-SHA512(SHA512(salt+pass+salt), salt, 1 or 100000, 256 bytes). */
    private fun createLocalKey(salt: ByteArray, passcode: ByteArray): ByteArray {
        val hashKey = sha512(salt + passcode + salt)
        val iterations = if (passcode.isEmpty()) 1 else 100000
        return pbkdf2HmacSha512(hashKey, salt, iterations, 256)
    }

    private fun pbkdf2HmacSha512(password: ByteArray, salt: ByteArray, iterations: Int, dkLen: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA512")
        mac.init(SecretKeySpec(password, "HmacSHA512"))
        val hLen = 64
        val blocks = (dkLen + hLen - 1) / hLen
        val out = ByteArray(blocks * hLen)
        val u = ByteArray(hLen)
        val saltBlock = ByteArray(salt.size + 4)
        System.arraycopy(salt, 0, saltBlock, 0, salt.size)
        for (block in 1..blocks) {
            saltBlock[salt.size] = ((block ushr 24) and 0xFF).toByte()
            saltBlock[salt.size + 1] = ((block ushr 16) and 0xFF).toByte()
            saltBlock[salt.size + 2] = ((block ushr 8) and 0xFF).toByte()
            saltBlock[salt.size + 3] = (block and 0xFF).toByte()
            mac.update(saltBlock)
            mac.doFinal(u, 0)
            val t = u.copyOf()
            for (i in 1 until iterations) {
                mac.update(u)
                mac.doFinal(u, 0)
                for (j in 0 until hLen) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            System.arraycopy(t, 0, out, (block - 1) * hLen, hLen)
        }
        return out.copyOf(dkLen)
    }

    /** tdesktop prepareAES_oldmtp (x = 8 for local storage, both directions). */
    private fun prepareAesOldmtp(key: ByteArray, msgKey: ByteArray): Pair<ByteArray, ByteArray> {
        val x = 8
        val sha1a = sha1(msgKey.copyOfRange(0, 16) + key.copyOfRange(x, x + 32))
        val sha1b = sha1(key.copyOfRange(x + 32, x + 48) + msgKey.copyOfRange(0, 16) + key.copyOfRange(x + 48, x + 64))
        val sha1c = sha1(key.copyOfRange(x + 64, x + 96) + msgKey.copyOfRange(0, 16))
        val sha1d = sha1(msgKey.copyOfRange(0, 16) + key.copyOfRange(x + 96, x + 128))
        val aesKey = sha1a.copyOfRange(0, 8) + sha1b.copyOfRange(8, 20) + sha1c.copyOfRange(4, 16)
        val aesIv = sha1a.copyOfRange(8, 20) + sha1b.copyOfRange(0, 8) + sha1c.copyOfRange(16, 20) + sha1d.copyOfRange(0, 8)
        return Pair(aesKey, aesIv)
    }

    /** IGE decryption: P_i = D(C_i xor P_{i-1}) xor C_{i-1}; iv[0:16] = C_0, iv[16:32] = P_0. */
    private fun igeDecrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
        var x = iv.copyOfRange(0, 16)
        var y = iv.copyOfRange(16, 32)
        val out = ByteArray(data.size)
        val block = ByteArray(16)
        val din = ByteArray(16)
        for (i in data.indices step 16) {
            System.arraycopy(data, i, block, 0, 16)
            for (j in 0 until 16) din[j] = (block[j].toInt() xor y[j].toInt()).toByte()
            val d = cipher.doFinal(din)
            for (j in 0 until 16) out[i + j] = (d[j].toInt() xor x[j].toInt()).toByte()
            y = out.copyOfRange(i, i + 16)
            x = block.copyOf()
        }
        return out
    }

    /** IGE encryption: C_i = E(P_i xor C_{i-1}) xor P_{i-1}; iv[0:16] = C_0, iv[16:32] = P_0. */
    private fun igeEncrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        var x = iv.copyOfRange(0, 16)
        var y = iv.copyOfRange(16, 32)
        val out = ByteArray(data.size)
        val pin = ByteArray(16)
        val ein = ByteArray(16)
        for (i in data.indices step 16) {
            System.arraycopy(data, i, pin, 0, 16)
            for (j in 0 until 16) ein[j] = (pin[j].toInt() xor x[j].toInt()).toByte()
            val e = cipher.doFinal(ein)
            for (j in 0 until 16) out[i + j] = (e[j].toInt() xor y[j].toInt()).toByte()
            x = out.copyOfRange(i, i + 16)
            y = pin.copyOf()
        }
        return out
    }

    /** tdesktop DecryptLocal: returns the payload AFTER the 4-byte length prefix. */
    private fun tdataDecryptLocal(encrypted: ByteArray, key: ByteArray): ByteArray? {
        if (encrypted.size <= 16 || encrypted.size % 16 != 0) return null
        val encKey = encrypted.copyOfRange(0, 16)
        val encData = encrypted.copyOfRange(16, encrypted.size)
        val (aesKey, aesIv) = prepareAesOldmtp(key, encKey)
        val dec = igeDecrypt(encData, aesKey, aesIv)
        val check = sha1(dec)
        for (i in 0 until 16) {
            if (check[i] != encKey[i]) return null
        }
        if (dec.size < 4) return null
        val dataLen = ((dec[0].toInt() and 0xFF) or ((dec[1].toInt() and 0xFF) shl 8) or
                ((dec[2].toInt() and 0xFF) shl 16) or ((dec[3].toInt() and 0xFF) shl 24))
        if (dataLen > dec.size || dataLen < 4) return null
        return dec.copyOfRange(4, dataLen)
    }

    /** tdesktop ReadFile: strip TDF$ magic, version and md5 trailer (lenient). */
    private fun tdataReadTdf(raw: ByteArray): ByteArray? {
        if (raw.size < 28) return null
        for (i in 0 until 4) {
            if (raw[i] != TDF_MAGIC[i]) return null
        }
        return raw.copyOfRange(8, raw.size - 16)
    }

    private fun rdInt32(b: ByteArray, pos: Int): Int? {
        if (pos + 4 > b.size) return null
        return (b[pos].toInt() and 0xFF) or ((b[pos + 1].toInt() and 0xFF) shl 8) or
                ((b[pos + 2].toInt() and 0xFF) shl 16) or ((b[pos + 3].toInt() and 0xFF) shl 24)
    }

    private fun rdInt64(b: ByteArray, pos: Int): Long? {
        if (pos + 8 > b.size) return null
        var v = 0L
        for (i in 7 downTo 0) v = (v shl 8) or (b[pos + i].toLong() and 0xFF)
        return v
    }

    private fun rdBytes(b: ByteArray, pos: Int): Pair<ByteArray, Int>? {
        val n = rdInt32(b, pos) ?: return null
        if (n < 0 || pos + 4 + n > b.size) return null
        return Pair(b.copyOfRange(pos + 4, pos + 4 + n), pos + 4 + n)
    }

    /** Parse tdata from a map of file name -> content (key_datas + D877F783D5D3EF8C*).
     * Returns (parsed, passwordNeeded). */
    @JvmStatic
    fun parseTdata(files: Map<String, ByteArray>, tdataPassword: String?): Pair<Parsed?, Boolean> {
        val keyDataEntry = files.entries.firstOrNull { it.key.startsWith("key_data") } ?: return Pair(null, false)
        val accountEntry = files.entries.firstOrNull { it.key.startsWith("D877F783D5D3EF8C") } ?: return Pair(null, false)
        try {
            val kd = tdataReadTdf(keyDataEntry.value) ?: return Pair(null, false)
            val (salt, p1) = rdBytes(kd, 0) ?: return Pair(null, false)
            val (keyEnc, _) = rdBytes(kd, p1) ?: return Pair(null, false)
            val passBytes = tdataPassword?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
            val passcodeKey = createLocalKey(salt, passBytes)
            val localKey = tdataDecryptLocal(keyEnc, passcodeKey)
            if (localKey == null) {
                // wrong/absent password (or empty) — ask for password if we didn't try one yet
                return Pair(null, tdataPassword == null)
            }
            if (localKey.size != 256) return Pair(null, false)
            val data = tdataReadTdf(accountEntry.value) ?: return Pair(null, false)
            val (encrypted, _) = rdBytes(data, 0) ?: return Pair(null, false)
            val inner = tdataDecryptLocal(encrypted, localKey) ?: return Pair(null, false)
            val blockId = rdInt32(inner, 0) ?: return Pair(null, false)
            if (blockId != MTP_AUTH_BLOCK_ID) return Pair(null, false)
            val (serialized, _) = rdBytes(inner, 4) ?: return Pair(null, false)
            var pos = 0
            var userId = rdInt32(serialized, 0)?.toLong() ?: return Pair(null, false)
            pos = 4
            var mainDc = rdInt32(serialized, pos) ?: return Pair(null, false)
            pos = 8
            val wide = ((userId and 0xFFFFFFFFL) or ((mainDc.toLong() and 0xFFFFFFFFL) shl 32))
            if (wide == WIDE_IDS_TAG) {
                userId = rdInt64(serialized, pos) ?: return Pair(null, false)
                pos += 8
                mainDc = rdInt32(serialized, pos) ?: return Pair(null, false)
                pos += 4
            }
            if (mainDc !in 1..5) return Pair(null, false)
            val keyCount = rdInt32(serialized, pos) ?: return Pair(null, false)
            pos += 4
            if (keyCount < 0 || keyCount > 16) return Pair(null, false)
            var authKey: ByteArray? = null
            for (i in 0 until keyCount) {
                val dc = rdInt32(serialized, pos) ?: return Pair(null, false)
                pos += 4
                if (pos + 256 > serialized.size) return Pair(null, false)
                val k = serialized.copyOfRange(pos, pos + 256)
                pos += 256
                if (dc == mainDc) authKey = k
            }
            val destroyCount = rdInt32(serialized, pos)
            if (destroyCount != null && destroyCount in 0..16) {
                pos += 4 + destroyCount * (4 + 256)
            }
            val key = authKey ?: return Pair(null, false)
            val address = if (mainDc == 1) "149.154.175.53" else if (mainDc == 2) "149.154.167.51" else if (mainDc == 3) "149.154.175.100" else if (mainDc == 4) "149.154.167.91" else "91.108.56.130"
            return Pair(Parsed(mainDc, key, address, 443, userId, false), false)
        } catch (t: Throwable) {
            FileLog.e(t)
            return Pair(null, false)
        }
    }

    // ========================================================================
    // Login flow
    // ========================================================================

    /**
     * Log into a free account slot using the parsed session.
     * The auth key is installed directly on the session's datacenter and the verify
     * request is sent to THAT datacenter explicitly (no moveToDatacenter race, no
     * address overrides — official endpoints always accept the same DC key).
     */
    @JvmStatic
    fun login(fragment: BaseFragment?, parsed: Parsed, onResult: LoginCallback) {
        var account = -1
        for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            if (!AccountInstance.getInstance(a).getUserConfig().isClientActivated()) {
                account = a
                break
            }
        }
        if (account == -1) {
            onResult.onResult(RESULT_NO_FREE_SLOT, -1, null)
            return
        }
        val acc = account
        val userConfig = UserConfig.getInstance(acc)
        userConfig.clearConfig()
        ConnectionsManager.getInstance(acc).cleanup(true)

        val cm = ConnectionsManager.getInstance(acc)
        cm.setDatacenterAuthKey(parsed.dcId, parsed.authKey)
        cm.moveToDatacenter(parsed.dcId)

        AndroidUtilities.runOnUIThread({ sendVerify(acc, parsed.dcId, 0, fragment, onResult) }, 100)
    }

    private fun sendVerify(account: Int, dcId: Int, attempt: Int, fragment: BaseFragment?, onResult: LoginCallback) {
        val req = TLRPC.TL_users_getUsers()
        req.id.add(TLRPC.TL_inputUserSelf())
        val answered = java.util.concurrent.atomic.AtomicBoolean(false)
        // Send explicitly to the session's datacenter. The account is NOT activated yet
        // (native currentUserId == 0) and the DC is not marked "authorized", so without
        // RequestFlagWithoutLogin the request would sit in waitingLoginRequests forever,
        // and without RequestFlagEnableUnauthorized it would be parked waiting for an
        // export/import authorization dance it doesn't need (the imported key IS the
        // authorization). Same flags Telegram uses for its own pre-login requests.
        val requestToken = ConnectionsManager.getInstance(account).sendRequest(
            req,
            { response, error ->
                if (!answered.compareAndSet(false, true)) return@sendRequest
                try {
                    MoGramCrashGuard.logMsg("SessionImport", "verify attempt $attempt resp=${response?.javaClass?.simpleName} err=${error?.text}")
                } catch (t: Throwable) {
                    FileLog.e(t)
                }
                AndroidUtilities.runOnUIThread {
                    if (response is Vector<*>) {
                        @Suppress("UNCHECKED_CAST")
                        val vector = response as Vector<TLRPC.User>
                        val user = vector.objects.firstOrNull()
                        if (user != null) {
                            activate(account, user)
                            onResult.onResult(RESULT_OK, account, user.first_name)
                        } else {
                            onResult.onResult(RESULT_ERROR, account, null)
                        }
                        return@runOnUIThread
                    }
                    if (error != null) {
                        val text = error.text ?: ""
                        val migrate = Regex("(PHONE|NETWORK|SESSION)_MIGRATE_(\\d+)").find(text)
                        if (migrate != null && attempt < 2) {
                            val target = migrate.groupValues[2].toInt()
                            ConnectionsManager.getInstance(account).moveToDatacenter(target)
                            AndroidUtilities.runOnUIThread({ sendVerify(account, target, attempt + 1, fragment, onResult) }, 250)
                            return@runOnUIThread
                        }
                        if (text.contains("AUTH_KEY_UNREGISTERED") || text.contains("SESSION_REVOKED") || text.contains("USER_DEACTIVATED") || text.contains("AUTH_KEY_DUPLICATED") || text.contains("SESSION_EXPIRED")) {
                            onResult.onResult(RESULT_KEY_REJECTED, account, text)
                            return@runOnUIThread
                        }
                        if (attempt < 2) {
                            AndroidUtilities.runOnUIThread({ sendVerify(account, dcId, attempt + 1, fragment, onResult) }, 400)
                            return@runOnUIThread
                        }
                        onResult.onResult(RESULT_ERROR, account, text)
                        return@runOnUIThread
                    }
                    onResult.onResult(RESULT_ERROR, account, null)
                }
            },
            null,
            null,
            ConnectionsManager.RequestFlagFailOnServerErrors or ConnectionsManager.RequestFlagWithoutLogin or ConnectionsManager.RequestFlagEnableUnauthorized,
            dcId,
            ConnectionsManager.ConnectionTypeGeneric,
            true
        )
        // Hard timeout: never leave the user spinning on a stalled connection.
        val watchdog = Runnable {
            if (answered.compareAndSet(false, true)) {
                try {
                    ConnectionsManager.getInstance(account).cancelRequest(requestToken, false)
                } catch (t: Throwable) {
                    FileLog.e(t)
                }
                try {
                    MoGramCrashGuard.logMsg("SessionImport", "verify attempt $attempt TIMEOUT")
                } catch (t: Throwable) {
                    FileLog.e(t)
                }
                if (attempt < 2) {
                    sendVerify(account, dcId, attempt + 1, fragment, onResult)
                } else {
                    onResult.onResult(RESULT_ERROR, account, "timeout")
                }
            }
        }
        AndroidUtilities.runOnUIThread(watchdog, if (attempt == 0) 15000L else 12000L)
    }

    private fun activate(account: Int, user: TLRPC.User) {
        val userConfig = UserConfig.getInstance(account)
        ConnectionsManager.getInstance(account).setUserId(user.id)
        userConfig.setCurrentUser(user)
        userConfig.saveConfig(true)
        MessagesController.getInstance(account).putUser(user, false)
        val users = ArrayList<TLRPC.User>()
        users.add(user)
        MessagesStorage.getInstance(account).putUsersAndChats(users, null, true, true)
        ContactsController.getInstance(account).checkAppAccount()
        if (user.bot) {
            // MoGram PRO: bots must keep the persistent background connection
            try {
                ConnectionsManager.getInstance(account).setPushConnectionEnabled(true)
            } catch (t: Throwable) {
                FileLog.e(t)
            }
        }
        MessagesController.getInstance(account).loadAppConfig()
        MessagesController.getInstance(account).checkPeerColors(false)
        ConnectionsManager.getInstance(account).updateDcSettings()
    }
}
