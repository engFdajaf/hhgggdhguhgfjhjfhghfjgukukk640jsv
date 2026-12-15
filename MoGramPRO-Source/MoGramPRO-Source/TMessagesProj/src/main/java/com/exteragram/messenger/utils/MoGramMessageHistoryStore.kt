package com.exteragram.messenger.utils

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Environment
import com.exteragram.messenger.utils.MoGramDeletedMessageHistory
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import java.io.File

/** Device-local extension store for edit versions, copied cached attachments, and observed updates. */
object MoGramMessageHistoryStore {
    const val TYPE_DELETED = "deleted"
    const val TYPE_EDITED = "edited"
    private const val DB_NAME = "mogram_message_history.db"
    private const val PREF_EDITED = "mogram_edited_history_enabled"
    private const val PREF_MEDIA = "mogram_history_save_media"
    private const val PREF_READ = "mogram_read_history_enabled"
    private const val PREF_LAST_SEEN = "mogram_last_seen_history_enabled"
    private const val PREF_EXCLUSIONS = "mogram_history_excluded_dialogs"
    private const val PREF_LIMIT_MB = "mogram_history_attachment_limit_mb"
    private const val MAX_LOG_ROWS = 1000
    private const val LOG_RETENTION_MS = 30L * 24 * 60 * 60 * 1000

    data class HistoryEntry(val id: Long, val dialogId: Long, val messageId: Int, val eventAt: Long, val text: String, val hasAttachment: Boolean)
    data class ReadEntry(val dialogId: Long, val direction: String, val maxId: Int, val unreadCount: Int, val observedAt: Long)
    data class LastSeenEntry(val userId: Long, val status: String, val expires: Int, val observedAt: Long)

    @Volatile private var helper: HistoryDb? = null
    private fun prefs() = MessagesController.getGlobalMainSettings()
    private fun db(): SQLiteDatabase {
        var current = helper
        if (current == null) synchronized(this) {
            current = helper
            if (current == null) {
                current = HistoryDb(ApplicationLoader.applicationContext.applicationContext)
                helper = current
            }
        }
        return current!!.writableDatabase
    }

    @JvmStatic fun isEditedEnabled() = prefs().getBoolean(PREF_EDITED, false)
    @JvmStatic fun setEditedEnabled(value: Boolean) = prefs().edit().putBoolean(PREF_EDITED, value).apply()
    @JvmStatic fun isMediaEnabled() = prefs().getBoolean(PREF_MEDIA, false)
    @JvmStatic fun setMediaEnabled(value: Boolean) {
        prefs().edit().putBoolean(PREF_MEDIA, value).apply()
        if (value) trimAttachments()
    }
    @JvmStatic fun isReadEnabled() = prefs().getBoolean(PREF_READ, false)
    @JvmStatic fun setReadEnabled(value: Boolean) = prefs().edit().putBoolean(PREF_READ, value).apply()
    @JvmStatic fun isLastSeenEnabled() = prefs().getBoolean(PREF_LAST_SEEN, false)
    @JvmStatic fun setLastSeenEnabled(value: Boolean) = prefs().edit().putBoolean(PREF_LAST_SEEN, value).apply()
    @JvmStatic fun storageLimitMb() = prefs().getInt(PREF_LIMIT_MB, 1024)
    @JvmStatic fun setStorageLimitMb(value: Int) { prefs().edit().putInt(PREF_LIMIT_MB, value).apply(); trimAttachments() }
    @JvmStatic fun attachmentDirectory(): File {
        val context = ApplicationLoader.applicationContext.applicationContext
        val root = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        return File(root, "MoGram/Saved Attachments")
    }

    @JvmStatic fun isExcluded(dialogId: Long): Boolean = prefs().getStringSet(PREF_EXCLUSIONS, emptySet())?.contains(dialogId.toString()) == true
    @JvmStatic fun excludedDialogs(): Set<Long> = prefs().getStringSet(PREF_EXCLUSIONS, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    @JvmStatic fun addExclusion(dialogId: Long) {
        val values = prefs().getStringSet(PREF_EXCLUSIONS, emptySet()).orEmpty().toMutableSet()
        values.add(dialogId.toString())
        prefs().edit().putStringSet(PREF_EXCLUSIONS, values).apply()
    }
    @JvmStatic fun removeExclusion(dialogId: Long) {
        val values = prefs().getStringSet(PREF_EXCLUSIONS, emptySet()).orEmpty().toMutableSet()
        values.remove(dialogId.toString())
        prefs().edit().putStringSet(PREF_EXCLUSIONS, values).apply()
    }

    /** Capture the previous local message version. Never fetches historical content from Telegram. */
    @JvmStatic fun archiveEdited(account: Int, dialogId: Long, previous: TLRPC.Message, revisionAt: Long) {
        try {
            if (!isEditedEnabled() || isExcluded(dialogId) || previous.action != null || dialogId == 0L) return
            val text = previous.message?.take(4096).orEmpty()
            val hasAttachment = previous.media != null && previous.media !is TLRPC.TL_messageMediaEmpty
            if (text.isBlank() && !hasAttachment) return
            synchronized(this) {
                val values = ContentValues().apply {
                    put("account", account); put("dialog_id", dialogId); put("message_id", previous.id)
                    put("message_date", previous.date); put("event_at", revisionAt); put("text", text)
                    put("has_attachment", if (hasAttachment) 1 else 0)
                }
                db().insertWithOnConflict("edited_messages", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                prune("edited_messages", "event_at", revisionAt)
            }
            archiveAttachments(account, dialogId, previous, TYPE_EDITED, revisionAt)
        } catch (e: Exception) { FileLog.e(e) }
    }

    /** Copies only files already present on this device, before Telegram's deletion cleanup runs. */
    @JvmStatic fun archiveAttachments(account: Int, dialogId: Long, message: TLRPC.Message, eventType: String, eventAt: Long) {
        if (!isMediaEnabled() || isExcluded(dialogId) || message.action != null) return
        try {
            val candidates = ArrayList<File>()
            message.attachPath?.takeIf { it.isNotBlank() }?.let { candidates.add(File(it)) }
            val loader = FileLoader.getInstance(account)
            when (val media = message.media) {
                is TLRPC.TL_messageMediaDocument -> media.document?.let { candidates.add(loader.getPathToAttach(it)) }
                is TLRPC.TL_messageMediaPhoto -> media.photo?.sizes?.sortedByDescending { it.size }?.forEach { candidates.add(loader.getPathToAttach(it)) }
            }
            val sources = candidates.distinctBy { it.absolutePath }.filter { it.isFile && it.length() > 0L }
            if (sources.isEmpty()) return
            val directory = attachmentDirectory()
            if (!directory.exists() && !directory.mkdirs()) return
            sources.forEachIndexed { index, source ->
                val ext = source.extension.take(12).filter { it.isLetterOrDigit() }.ifBlank { "bin" }
                val target = File(directory, "${eventType}_${account}_${dialogId}_${message.id}_${eventAt}_$index.$ext")
                if (!target.exists()) source.copyTo(target, overwrite = false)
                if (target.isFile && target.length() > 0) {
                    synchronized(this) {
                        val values = ContentValues().apply {
                            put("account", account); put("dialog_id", dialogId); put("message_id", message.id)
                            put("event_type", eventType); put("event_at", eventAt); put("path", target.absolutePath)
                            put("size", target.length()); put("file_name", target.name)
                        }
                        db().insertWithOnConflict("attachments", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                    }
                }
            }
            trimAttachments()
        } catch (e: Exception) { FileLog.e(e) }
    }

    @JvmStatic fun recordRead(account: Int, dialogId: Long, direction: String, maxId: Int, unreadCount: Int) {
        if (!isReadEnabled() || isExcluded(dialogId) || dialogId == 0L) return
        try {
            val now = System.currentTimeMillis()
            synchronized(this) {
                val values = ContentValues().apply {
                    put("account", account); put("dialog_id", dialogId); put("direction", direction)
                    put("max_id", maxId); put("unread_count", unreadCount); put("observed_at", now)
                }
                db().insert("read_events", null, values)
                prune("read_events", "observed_at", now)
            }
        } catch (e: Exception) { FileLog.e(e) }
    }

    @JvmStatic fun recordLastSeen(account: Int, userId: Long, status: TLRPC.UserStatus?) {
        if (!isLastSeenEnabled() || userId <= 0L || status == null || isExcluded(userId)) return
        try {
            val now = System.currentTimeMillis()
            synchronized(this) {
                val values = ContentValues().apply {
                    put("account", account); put("user_id", userId); put("status", status.javaClass.simpleName)
                    put("expires", status.expires); put("observed_at", now)
                }
                db().insert("last_seen_events", null, values)
                prune("last_seen_events", "observed_at", now)
            }
        } catch (e: Exception) { FileLog.e(e) }
    }

    @JvmStatic fun editedEntries(): List<HistoryEntry> = synchronized(this) {
        val result = ArrayList<HistoryEntry>()
        db().query("edited_messages", arrayOf("id", "dialog_id", "message_id", "event_at", "text", "has_attachment"), null, null, null, null, "event_at DESC", "500").use { c ->
            while (c.moveToNext()) result.add(HistoryEntry(c.getLong(0), c.getLong(1), c.getInt(2), c.getLong(3), c.getString(4).orEmpty(), c.getInt(5) != 0))
        }
        result
    }
    @JvmStatic fun readEntries(): List<ReadEntry> = synchronized(this) {
        val result = ArrayList<ReadEntry>()
        db().query("read_events", arrayOf("dialog_id", "direction", "max_id", "unread_count", "observed_at"), null, null, null, null, "observed_at DESC", "200").use { c ->
            while (c.moveToNext()) result.add(ReadEntry(c.getLong(0), c.getString(1), c.getInt(2), c.getInt(3), c.getLong(4)))
        }
        result
    }
    @JvmStatic fun lastSeenEntries(): List<LastSeenEntry> = synchronized(this) {
        val result = ArrayList<LastSeenEntry>()
        db().query("last_seen_events", arrayOf("user_id", "status", "expires", "observed_at"), null, null, null, null, "observed_at DESC", "200").use { c ->
            while (c.moveToNext()) result.add(LastSeenEntry(c.getLong(0), c.getString(1).orEmpty(), c.getInt(2), c.getLong(3)))
        }
        result
    }
    @JvmStatic fun clearObservationLogs() = synchronized(this) { db().delete("read_events", null, null) + db().delete("last_seen_events", null, null) }
    @JvmStatic fun clearEditedHistory() = synchronized(this) { db().delete("edited_messages", null, null) }
    @JvmStatic fun attachmentCount(): Int = synchronized(this) { db().rawQuery("SELECT COUNT(*) FROM attachments", null).use { if (it.moveToFirst()) it.getInt(0) else 0 } }
    @JvmStatic fun attachmentBytes(): Long = synchronized(this) { db().rawQuery("SELECT COALESCE(SUM(size),0) FROM attachments", null).use { if (it.moveToFirst()) it.getLong(0) else 0L } }

    @JvmStatic fun trimAttachments() = synchronized(this) {
        val now = System.currentTimeMillis()
        val expired = ArrayList<Pair<Long, String>>()
        db().query("attachments", arrayOf("id", "path"), "event_at < ?", arrayOf((now - LOG_RETENTION_MS).toString()), null, null, null).use { c ->
            while (c.moveToNext()) expired.add(c.getLong(0) to c.getString(1))
        }
        expired.forEach { (id, path) ->
            try { val file = File(path); if (file.isFile && file.canonicalPath.startsWith(attachmentDirectory().canonicalPath + File.separator)) file.delete() } catch (_: Exception) { }
            db().delete("attachments", "id = ?", arrayOf(id.toString()))
        }
        val limitMb = storageLimitMb()
        if (limitMb == 0) return@synchronized
        val limit = limitMb.toLong() * 1024L * 1024L
        val rows = ArrayList<Triple<Long, String, Long>>()
        db().query("attachments", arrayOf("id", "path", "size"), null, null, null, null, "event_at DESC, id DESC").use { c ->
            while (c.moveToNext()) rows.add(Triple(c.getLong(0), c.getString(1), c.getLong(2)))
        }
        var kept = 0L
        rows.forEach { (id, path, size) ->
            if (size <= 0L || kept + size > limit) {
                try { val file = File(path); if (file.isFile && file.canonicalPath.startsWith(attachmentDirectory().canonicalPath + File.separator)) file.delete() } catch (_: Exception) { }
                db().delete("attachments", "id = ?", arrayOf(id.toString()))
            } else kept += size
        }
    }

    private fun prune(table: String, timeColumn: String, now: Long) {
        db().delete(table, "$timeColumn < ?", arrayOf((now - LOG_RETENTION_MS).toString()))
        db().execSQL("DELETE FROM $table WHERE rowid NOT IN (SELECT rowid FROM $table ORDER BY $timeColumn DESC, rowid DESC LIMIT $MAX_LOG_ROWS)")
    }

    private class HistoryDb(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE edited_messages (id INTEGER PRIMARY KEY AUTOINCREMENT, account INTEGER NOT NULL, dialog_id INTEGER NOT NULL, message_id INTEGER NOT NULL, message_date INTEGER NOT NULL, event_at INTEGER NOT NULL, text TEXT NOT NULL, has_attachment INTEGER NOT NULL, UNIQUE(account, dialog_id, message_id, event_at))")
            db.execSQL("CREATE INDEX edited_messages_time_idx ON edited_messages(event_at DESC)")
            db.execSQL("CREATE TABLE attachments (id INTEGER PRIMARY KEY AUTOINCREMENT, account INTEGER NOT NULL, dialog_id INTEGER NOT NULL, message_id INTEGER NOT NULL, event_type TEXT NOT NULL, event_at INTEGER NOT NULL, path TEXT NOT NULL UNIQUE, size INTEGER NOT NULL, file_name TEXT NOT NULL)")
            db.execSQL("CREATE INDEX attachments_time_idx ON attachments(event_at DESC)")
            db.execSQL("CREATE TABLE read_events (id INTEGER PRIMARY KEY AUTOINCREMENT, account INTEGER NOT NULL, dialog_id INTEGER NOT NULL, direction TEXT NOT NULL, max_id INTEGER NOT NULL, unread_count INTEGER NOT NULL, observed_at INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX read_events_time_idx ON read_events(observed_at DESC)")
            db.execSQL("CREATE TABLE last_seen_events (id INTEGER PRIMARY KEY AUTOINCREMENT, account INTEGER NOT NULL, user_id INTEGER NOT NULL, status TEXT NOT NULL, expires INTEGER NOT NULL, observed_at INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX last_seen_events_time_idx ON last_seen_events(observed_at DESC)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
