package com.exteragram.messenger.utils

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.tgnet.TLRPC

/** Local text-only archive. Attachments, secret chats, and service actions are not retained. */
object MoGramDeletedMessageHistory {
    private const val PREF_ENABLED = "mogram_deleted_history_enabled"
    private const val DB_NAME = "mogram_deleted_history.db"
    private const val TABLE = "deleted_messages"
    private const val MAX_ENTRIES = 500
    private const val RETENTION_MS = 30L * 24 * 60 * 60 * 1000
    private const val MAX_TEXT_LENGTH = 4096

    data class Entry(
        val id: Long,
        val dialogId: Long,
        val messageId: Int,
        val messageDate: Int,
        val deletedAt: Long,
        val text: String,
        val hasAttachment: Boolean
    )

    @Volatile private var helper: ArchiveDb? = null

    @JvmStatic fun isEnabled(): Boolean = MessagesController.getGlobalMainSettings().getBoolean(PREF_ENABLED, false)
    @JvmStatic fun setEnabled(enabled: Boolean) {
        MessagesController.getGlobalMainSettings().edit().putBoolean(PREF_ENABLED, enabled).apply()
    }

    private fun db(): SQLiteDatabase {
        var current = helper
        if (current == null) {
            synchronized(this) {
                current = helper
                if (current == null) {
                    val context = ApplicationLoader.applicationContext.applicationContext
                    current = ArchiveDb(context)
                    helper = current
                }
            }
        }
        return current!!.writableDatabase
    }

    /** Called on MessagesStorage's queue before the source row is deleted. */
    @JvmStatic
    fun archive(account: Int, dialogId: Long, message: TLRPC.Message) {
        try {
            if (!isEnabled() || MoGramMessageHistoryStore.isExcluded(dialogId) || message.action != null) return
            val text = message.message?.trim().orEmpty().take(MAX_TEXT_LENGTH)
            val hasAttachment = message.media != null && message.media !is TLRPC.TL_messageMediaEmpty
            if (text.isEmpty() && !hasAttachment) return

            val deletedAt = System.currentTimeMillis()
            synchronized(this) {
                val database = db()
                val values = ContentValues().apply {
                    put("account", account)
                    put("dialog_id", dialogId)
                    put("message_id", message.id)
                    put("message_date", message.date)
                    put("deleted_at", deletedAt)
                    put("text", text)
                    put("has_attachment", if (hasAttachment) 1 else 0)
                }
                database.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                database.delete(TABLE, "deleted_at < ?", arrayOf((deletedAt - RETENTION_MS).toString()))
                database.execSQL("DELETE FROM $TABLE WHERE id NOT IN (SELECT id FROM $TABLE ORDER BY deleted_at DESC, id DESC LIMIT $MAX_ENTRIES)")
            }
            MoGramMessageHistoryStore.archiveAttachments(account, dialogId, message, MoGramMessageHistoryStore.TYPE_DELETED, deletedAt)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    @JvmStatic
    fun entries(): List<Entry> = synchronized(this) {
        val result = ArrayList<Entry>()
        val database = db()
        database.delete(TABLE, "deleted_at < ?", arrayOf((System.currentTimeMillis() - RETENTION_MS).toString()))
        database.query(TABLE, arrayOf("id", "dialog_id", "message_id", "message_date", "deleted_at", "text", "has_attachment"), null, null, null, null, "deleted_at DESC, id DESC").use { cursor ->
            while (cursor.moveToNext()) {
                result.add(Entry(
                    cursor.getLong(0), cursor.getLong(1), cursor.getInt(2), cursor.getInt(3),
                    cursor.getLong(4), cursor.getString(5).orEmpty(), cursor.getInt(6) != 0
                ))
            }
        }
        result
    }

    @JvmStatic fun delete(id: Long) = synchronized(this) { db().delete(TABLE, "id = ?", arrayOf(id.toString())) }
    @JvmStatic fun clear() = synchronized(this) { db().delete(TABLE, null, null) }

    private class ArchiveDb(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE $TABLE (id INTEGER PRIMARY KEY AUTOINCREMENT, account INTEGER NOT NULL, dialog_id INTEGER NOT NULL, message_id INTEGER NOT NULL, message_date INTEGER NOT NULL, deleted_at INTEGER NOT NULL, text TEXT NOT NULL, has_attachment INTEGER NOT NULL, UNIQUE(account, dialog_id, message_id))")
            db.execSQL("CREATE INDEX deleted_messages_time_idx ON $TABLE(deleted_at DESC)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
