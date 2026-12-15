/*
 * Local session export support. Session data is a bearer credential.
 * Licensed with the rest of this application under its project terms.
 */
package com.exteragram.messenger.preferences

import org.telegram.messenger.R

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

internal enum class SessionExportFormat(
    val label: String,
    val supported: Boolean,
    val unsupportedMessageRes: Int = 0,
    val filenameBase: String = "",
    val sqliteType: Int = 0
) {
    TELETHON_SQLITE("Telethon SQLite Session", true, filenameBase = "telethon", sqliteType = 1),
    TELETHON_STRING("Telethon String Session", true, filenameBase = "telethon_string"),
    JSON("JSON Session", false, R.string.SgramSessionExportJsonUnsupported),
    PYROGRAM_SQLITE("Pyrogram SQLite Session", true, filenameBase = "pyrogram", sqliteType = 2),
    GRAMJS("GramJS Session", false, R.string.SgramSessionExportGramUnsupported),
    GRAMJS_STRING("GramJS StringSession", true, filenameBase = "gramjs_string"),
    TELEGRAM_TDATA("Telegram Desktop TData", false, R.string.SgramSessionExportTdataUnsupported),
    MADELINEPROTO("MadelineProto Session", false, R.string.SgramSessionExportMadelineUnsupported),
    TDLIB("TDLib Session", false, R.string.SgramSessionExportTdlibUnsupported)
}

internal object SessionExportService {
    private const val SNAPSHOT_VERSION = 1
    private const val AUTH_KEY_LENGTH = 256

    private data class Snapshot(
        val dcId: Int,
        val serverAddress: String,
        val port: Int,
        val authKey: ByteArray
    )

    /** Exports only into Android's local Downloads collection, never through a share/provider chooser. */
    fun export(
        context: Context,
        format: SessionExportFormat,
        nativeData: ByteArray,
        accountUserId: Long,
        accountIsBot: Boolean,
        apiId: Int
    ): String {
        if (!format.supported) {
            nativeData.fill(0)
            throw IllegalArgumentException("Unsupported session format")
        }
        if (accountUserId <= 0) {
            nativeData.fill(0)
            throw IllegalArgumentException("No signed-in account is available")
        }
        val snapshot = try {
            parseSnapshot(nativeData)
        } catch (error: Throwable) {
            nativeData.fill(0)
            throw error
        }
        var tempDatabase: File? = null
        var payload: ByteArray? = null
        try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val extension = if (format.sqliteType != 0) "session" else "txt"
            val filename = "mogram_${format.filenameBase}_${accountUserId}_${stamp}.$extension"
            val mimeType = if (format.sqliteType != 0) "application/x-sqlite3" else "text/plain"
            if (format.sqliteType != 0) {
                tempDatabase = createDatabase(context, format.sqliteType, snapshot, accountUserId, accountIsBot, apiId)
            } else {
                payload = when (format) {
                    SessionExportFormat.TELETHON_STRING -> telethonString(snapshot)
                    SessionExportFormat.GRAMJS_STRING -> gramJsString(snapshot)
                    else -> error("No encoder is registered for this format")
                }
            }
            writeLocalDownload(context, filename, mimeType, tempDatabase, payload)
            return filename
        } finally {
            snapshot.authKey.fill(0)
            nativeData.fill(0)
            payload?.fill(0)
            tempDatabase?.let { file ->
                file.delete()
                File(file.path + "-journal").delete()
                File(file.path + "-wal").delete()
                File(file.path + "-shm").delete()
            }
        }
    }

    private fun parseSnapshot(data: ByteArray): Snapshot {
        val buffer = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        require(data.size >= 20) { "Incomplete native session data" }
        require(buffer.int == SNAPSHOT_VERSION) { "Unknown native session data version" }
        val dcId = buffer.int
        val port = buffer.int
        val addressLength = buffer.int
        require(dcId in 1..5 && port in 1..65535 && addressLength in 1..255) { "Invalid data-center metadata" }
        require(buffer.remaining() >= addressLength + 4) { "Incomplete data-center address" }
        val addressBytes = ByteArray(addressLength)
        buffer.get(addressBytes)
        val address = addressBytes.toString(Charsets.UTF_8)
        require(address.matches(Regex("[0-9a-fA-F:.]+"))) { "The data-center address is not a numeric IP address" }
        val keyLength = buffer.int
        require(keyLength == AUTH_KEY_LENGTH && buffer.remaining() == AUTH_KEY_LENGTH) { "Invalid auth-key size" }
        val ipBytes = InetAddress.getByName(address).address
        require(ipBytes.size == 4 || ipBytes.size == 16) { "Unsupported IP address family" }
        val key = ByteArray(keyLength)
        buffer.get(key)
        return Snapshot(dcId, address, port, key)
    }

    private fun telethonString(snapshot: Snapshot): ByteArray {
        val raw = ByteArrayOutputStream(1 + 16 + 2 + AUTH_KEY_LENGTH)
        DataOutputStream(raw).use { output ->
            output.writeByte(snapshot.dcId)
            output.write(InetAddress.getByName(snapshot.serverAddress).address)
            output.writeShort(snapshot.port)
            output.write(snapshot.authKey)
        }
        val session = "1" + Base64.encodeToString(raw.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP)
        return session.toByteArray(Charsets.US_ASCII)
    }

    private fun gramJsString(snapshot: Snapshot): ByteArray {
        val ip = InetAddress.getByName(snapshot.serverAddress).address
        val raw = ByteArrayOutputStream(1 + 18 + 255 + 2 + AUTH_KEY_LENGTH)
        DataOutputStream(raw).use { output ->
            output.writeByte(snapshot.dcId)
            if (ip.size == 4) {
                output.write(ip)
            } else {
                val address = snapshot.serverAddress.toByteArray(Charsets.UTF_8)
                require(address.size <= 100) { "IPv6 address is too long for GramJS StringSession" }
                output.writeShort(address.size)
                output.write(address)
            }
            output.writeShort(snapshot.port)
            output.write(snapshot.authKey)
        }
        val session = "1" + Base64.encodeToString(raw.toByteArray(), Base64.NO_WRAP)
        return session.toByteArray(Charsets.US_ASCII)
    }

    private fun createDatabase(
        context: Context,
        type: Int,
        snapshot: Snapshot,
        userId: Long,
        isBot: Boolean,
        apiId: Int
    ): File {
        val file = File(context.cacheDir, "session_export_${UUID.randomUUID()}.session")
        file.delete()
        val database = SQLiteDatabase.openOrCreateDatabase(file.absolutePath, null)
        try {
            database.beginTransaction()
            if (type == 1) {
                database.execSQL("CREATE TABLE version (version integer primary key)")
                database.execSQL("CREATE TABLE sessions (dc_id integer primary key, server_address text, port integer, auth_key blob, takeout_id integer)")
                database.execSQL("CREATE TABLE entities (id integer primary key, hash integer not null, username text, phone integer, name text, date integer)")
                database.execSQL("CREATE TABLE sent_files (md5_digest blob, file_size integer, type integer, id integer, hash integer, primary key(md5_digest, file_size, type))")
                database.execSQL("CREATE TABLE update_state (id integer primary key, pts integer, qts integer, date integer, seq integer)")
                database.execSQL("INSERT INTO version (version) VALUES (7)")
                database.execSQL(
                    "INSERT INTO sessions (dc_id, server_address, port, auth_key, takeout_id) VALUES (?, ?, ?, ?, NULL)",
                    arrayOf(snapshot.dcId, snapshot.serverAddress, snapshot.port, snapshot.authKey)
                )
                database.execSQL("PRAGMA user_version = 7")
            } else {
                database.execSQL("CREATE TABLE sessions (dc_id INTEGER PRIMARY KEY, api_id INTEGER, test_mode INTEGER, auth_key BLOB, date INTEGER NOT NULL, user_id INTEGER, is_bot INTEGER)")
                database.execSQL("CREATE TABLE peers (id INTEGER PRIMARY KEY, access_hash INTEGER, type INTEGER NOT NULL, username TEXT, phone_number TEXT, last_update_on INTEGER NOT NULL DEFAULT (CAST(STRFTIME('%s', 'now') AS INTEGER)))")
                database.execSQL("CREATE TABLE version (number INTEGER PRIMARY KEY)")
                database.execSQL("CREATE INDEX idx_peers_id ON peers (id)")
                database.execSQL("CREATE INDEX idx_peers_username ON peers (username)")
                database.execSQL("CREATE INDEX idx_peers_phone_number ON peers (phone_number)")
                database.execSQL("CREATE TRIGGER trg_peers_last_update_on AFTER UPDATE ON peers BEGIN UPDATE peers SET last_update_on = CAST(STRFTIME('%s', 'now') AS INTEGER) WHERE id = NEW.id; END")
                database.execSQL("INSERT INTO version (number) VALUES (3)")
                database.execSQL(
                    "INSERT INTO sessions (dc_id, api_id, test_mode, auth_key, date, user_id, is_bot) VALUES (?, ?, 0, ?, ?, ?, ?)",
                    arrayOf(snapshot.dcId, apiId, snapshot.authKey, System.currentTimeMillis() / 1000, userId, if (isBot) 1 else 0)
                )
                database.execSQL("PRAGMA user_version = 3")
            }
            database.setTransactionSuccessful()
        } catch (error: Throwable) {
            file.delete()
            throw error
        } finally {
            database.endTransaction()
            database.close()
        }
        return file
    }

    private fun writeLocalDownload(
        context: Context,
        filename: String,
        mimeType: String,
        sourceFile: File?,
        payload: ByteArray?
    ) {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/MoGram PRO")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Could not create a local Downloads entry")
            try {
                val output = resolver.openOutputStream(uri, "w") ?: throw IOException("Could not open the local file")
                output.use { stream -> writePayload(stream, sourceFile, payload) }
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(uri, ready, null, null)
            } catch (error: Throwable) {
                resolver.delete(uri, null, null)
                throw error
            }
        } else {
            val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: File(context.filesDir, Environment.DIRECTORY_DOWNLOADS)
            val directory = File(base, "MoGram PRO")
            if (!directory.exists() && !directory.mkdirs()) throw IOException("Could not create the local folder")
            File(directory, filename).outputStream().use { stream -> writePayload(stream, sourceFile, payload) }
        }
    }

    private fun writePayload(output: java.io.OutputStream, sourceFile: File?, payload: ByteArray?) {
        if (sourceFile != null) {
            FileInputStream(sourceFile).use { input -> input.copyTo(output) }
        } else {
            output.write(payload ?: throw IOException("No session payload was generated"))
            output.flush()
        }
    }
}
