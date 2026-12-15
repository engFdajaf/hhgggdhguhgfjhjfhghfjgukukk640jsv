/*
    MoGram PRO — Auto-Posting scheduler.
    Tasks = targets (links/@usernames/dialogs) + messages (text/media) + schedule
    (specific times or repeat interval). Sends automatically while the app runs.
    Missed tasks are handled on app start per user choice (send now / skip).
*/
package com.exteragram.messenger.utils

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import java.io.File
import java.util.ArrayList

object MoGramAutoPost {

    const val KEY_MASTER = "mogram_autopost_enabled"

    class Msg {
        @JvmField var type: String = "text" // text | media
        @JvmField var text: String = ""
        @JvmField var path: String = ""
        @JvmField var mime: String = ""

        fun toJson(): JSONObject {
            val o = JSONObject()
            o.put("type", type)
            o.put("text", text)
            o.put("path", path)
            o.put("mime", mime)
            return o
        }

        companion object {
            fun fromJson(o: JSONObject): Msg {
                val m = Msg()
                m.type = o.optString("type", "text")
                m.text = o.optString("text", "")
                m.path = o.optString("path", "")
                m.mime = o.optString("mime", "")
                return m
            }
        }
    }

    class Target {
        @JvmField var input: String = "" // raw user input
        @JvmField var dialogId: Long = 0 // resolved
        @JvmField var title: String = ""

        fun toJson(): JSONObject {
            val o = JSONObject()
            o.put("input", input)
            o.put("dialogId", dialogId)
            o.put("title", title)
            return o
        }

        companion object {
            fun fromJson(o: JSONObject): Target {
                val t = Target()
                t.input = o.optString("input", "")
                t.dialogId = o.optLong("dialogId", 0)
                t.title = o.optString("title", "")
                return t
            }
        }
    }

    class Task {
        @JvmField var id: Long = 0
        @JvmField var account: Int = 0
        @JvmField var enabled: Boolean = true
        @JvmField var targets = ArrayList<Target>()
        @JvmField var messages = ArrayList<Msg>()
        @JvmField var mode: String = "once" // once | interval
        @JvmField var times = ArrayList<Long>() // epoch millis (mode=once)
        @JvmField var intervalMs: Long = 0 // mode=interval
        @JvmField var maxRuns: Int = 0 // 0/-1 = infinite
        @JvmField var silent: Boolean = false
        @JvmField var signature: String = ""
        @JvmField var missedAction: String = "send" // send | skip
        @JvmField var sentCount: Int = 0
        @JvmField var runsDone: Int = 0
        @JvmField var lastSent: Long = 0
        @JvmField var lastError: String = ""
        @JvmField var nextRun: Long = 0
        @JvmField var log = ArrayList<String>() // capped recent entries

        fun toJson(): JSONObject {
            val o = JSONObject()
            o.put("id", id)
            o.put("account", account)
            o.put("enabled", enabled)
            val ta = JSONArray()
            for (t in targets) ta.put(t.toJson())
            o.put("targets", ta)
            val ma = JSONArray()
            for (m in messages) ma.put(m.toJson())
            o.put("messages", ma)
            o.put("mode", mode)
            val sa = JSONArray()
            for (s in times) sa.put(s)
            o.put("times", sa)
            o.put("intervalMs", intervalMs)
            o.put("maxRuns", maxRuns)
            o.put("silent", silent)
            o.put("signature", signature)
            o.put("missedAction", missedAction)
            o.put("sentCount", sentCount)
            o.put("runsDone", runsDone)
            o.put("lastSent", lastSent)
            o.put("lastError", lastError)
            o.put("nextRun", nextRun)
            val la = JSONArray()
            for (l in log) la.put(l)
            o.put("log", la)
            return o
        }

        companion object {
            fun fromJson(o: JSONObject): Task {
                val t = Task()
                t.id = o.optLong("id", 0)
                t.account = o.optInt("account", 0)
                t.enabled = o.optBoolean("enabled", true)
                val ta = o.optJSONArray("targets")
                if (ta != null) for (i in 0 until ta.length()) t.targets.add(Target.fromJson(ta.getJSONObject(i)))
                val ma = o.optJSONArray("messages")
                if (ma != null) for (i in 0 until ma.length()) t.messages.add(Msg.fromJson(ma.getJSONObject(i)))
                t.mode = o.optString("mode", "once")
                val sa = o.optJSONArray("times")
                if (sa != null) for (i in 0 until sa.length()) t.times.add(sa.optLong(i))
                t.intervalMs = o.optLong("intervalMs", 0)
                t.maxRuns = o.optInt("maxRuns", 0)
                t.silent = o.optBoolean("silent", false)
                t.signature = o.optString("signature", "")
                t.missedAction = o.optString("missedAction", "send")
                t.sentCount = o.optInt("sentCount", 0)
                t.runsDone = o.optInt("runsDone", 0)
                t.lastSent = o.optLong("lastSent", 0)
                t.lastError = o.optString("lastError", "")
                t.nextRun = o.optLong("nextRun", 0)
                val la = o.optJSONArray("log")
                if (la != null) for (i in 0 until la.length()) t.log.add(la.optString(i))
                return t
            }
        }
    }

    private val tasks = ArrayList<Task>()
    private val lock = Any()
    private var loaded = false
    private val handler = Handler(Looper.getMainLooper())
    private var tickerRunning = false

    private fun storageDir(): File {
        val d = File(ApplicationLoader.applicationContext.filesDir, "mogram_autopost")
        if (!d.exists()) d.mkdirs()
        return d
    }

    private fun tasksFile(): File = File(storageDir(), "tasks.json")

    fun mediaDir(): File {
        val d = File(storageDir(), "media")
        if (!d.exists()) d.mkdirs()
        return d
    }

    // ---------- persistence ----------

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        try {
            val f = tasksFile()
            if (f.exists()) {
                val arr = JSONArray(f.readText())
                synchronized(lock) {
                    tasks.clear()
                    for (i in 0 until arr.length()) {
                        try { tasks.add(Task.fromJson(arr.getJSONObject(i))) } catch (t: Throwable) { FileLog.e(t) }
                    }
                }
            }
        } catch (t: Throwable) {
            FileLog.e(t)
        }
    }

    fun save() {
        try {
            val arr = JSONArray()
            synchronized(lock) {
                for (t in tasks) arr.put(t.toJson())
            }
            tasksFile().writeText(arr.toString())
        } catch (t: Throwable) {
            FileLog.e(t)
        }
    }

    // ---------- task api ----------

    fun getTasks(): ArrayList<Task> {
        ensureLoaded()
        synchronized(lock) { return ArrayList(tasks) }
    }

    fun getTask(id: Long): Task? {
        ensureLoaded()
        synchronized(lock) { return tasks.firstOrNull { it.id == id } }
    }

    fun putTask(task: Task) {
        ensureLoaded()
        synchronized(lock) {
            val idx = tasks.indexOfFirst { it.id == task.id }
            if (idx >= 0) tasks[idx] = task else tasks.add(task)
        }
        save()
    }

    fun deleteTask(id: Long) {
        ensureLoaded()
        synchronized(lock) { tasks.removeAll { it.id == id } }
        save()
    }

    fun newId(): Long = System.currentTimeMillis()

    fun isMasterEnabled(): Boolean = try {
        MessagesController.getGlobalMainSettings().getBoolean(KEY_MASTER, false)
    } catch (t: Throwable) { false }

    fun setMasterEnabled(v: Boolean) {
        MessagesController.getGlobalMainSettings().edit().putBoolean(KEY_MASTER, v).apply()
    }

    // ---------- scheduling ----------

    @JvmStatic
    fun onAppStart() {
        ensureLoaded()
        handleMissed()
        startTicker()
    }

    private fun handleMissed() {
        val now = System.currentTimeMillis()
        var changed = false
        synchronized(lock) {
            for (t in tasks) {
                if (!t.enabled) continue
                if ("once" == t.mode) {
                    val missed = t.times.filter { it <= now - 120_000L }
                    if (missed.isNotEmpty()) {
                        changed = true
                        t.times.removeAll { it <= now - 120_000L }
                        if ("send" == t.missedAction && UserConfig.getInstance(t.account).isClientActivated) {
                            addLog(t, "missed task -> sending now")
                            runOnUi { runTask(t) }
                        } else {
                            addLog(t, "missed task skipped")
                        }
                        if (t.times.isEmpty()) t.enabled = false
                    }
                } else if ("interval" == t.mode) {
                    if (t.nextRun in 1 until now - 120_000L) {
                        changed = true
                        if ("send" == t.missedAction && UserConfig.getInstance(t.account).isClientActivated) {
                            addLog(t, "missed interval -> sending now")
                            t.nextRun = now + t.intervalMs
                            runOnUi { runTask(t) }
                        } else {
                            t.nextRun = now + t.intervalMs
                            addLog(t, "missed interval skipped")
                        }
                    }
                }
            }
        }
        if (changed) save()
    }

    private fun startTicker() {
        if (tickerRunning) return
        tickerRunning = true
        handler.postDelayed(tickerRunnable, 15_000L)
    }

    private val tickerRunnable = object : Runnable {
        override fun run() {
            try {
                tick()
            } catch (t: Throwable) {
                FileLog.e(t)
            }
            handler.postDelayed(this, 15_000L)
        }
    }

    private fun tick() {
        if (!isMasterEnabled()) return
        val now = System.currentTimeMillis()
        val due = ArrayList<Task>()
        synchronized(lock) {
            for (t in tasks) {
                if (!t.enabled) continue
                if (!UserConfig.getInstance(t.account).isClientActivated) continue
                if ("once" == t.mode) {
                    val time = t.times.minOrNull()
                    if (time != null && time <= now) {
                        t.times.remove(time)
                        if (t.times.isEmpty()) t.enabled = false
                        due.add(t)
                    }
                } else if ("interval" == t.mode && t.intervalMs > 0) {
                    if (t.nextRun == 0L) {
                        t.nextRun = now + t.intervalMs
                        save()
                        continue
                    }
                    if (now >= t.nextRun) {
                        t.runsDone++
                        if (t.maxRuns > 0 && t.runsDone >= t.maxRuns) {
                            t.enabled = false
                            t.nextRun = 0
                        } else {
                            t.nextRun = now + t.intervalMs
                        }
                        due.add(t)
                    }
                }
            }
        }
        if (due.isNotEmpty()) {
            save()
            for (t in due) runTask(t)
        }
    }

    private fun runOnUi(r: Runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) r.run() else handler.post(r)
    }

    // ---------- sending ----------

    private fun addLog(t: Task, line: String) {
        val ts = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        t.log.add(0, "$ts | $line")
        while (t.log.size > 20) t.log.removeAt(t.log.size - 1)
    }

    @JvmStatic
    fun sendNow(taskId: Long) {
        val t = getTask(taskId) ?: return
        if (!UserConfig.getInstance(t.account).isClientActivated) return
        addLog(t, "manual send requested")
        runOnUi { runTask(t) }
    }

    private fun runTask(task: Task) {
        val account = task.account
        if (!UserConfig.getInstance(account).isClientActivated) return
        ensureLoaded()
        val unresolvedInputs = ArrayList<String>()
        synchronized(lock) {
            for (tr in task.targets) {
                if (tr.dialogId != 0L) continue
                if (!tryResolveCached(tr, account)) unresolvedInputs.add(tr.input)
            }
        }
        if (unresolvedInputs.isEmpty()) {
            deliver(task)
            return
        }
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)
        val remaining = java.util.concurrent.atomic.AtomicInteger(unresolvedInputs.size)
        val finish = Runnable {
            if (finished.compareAndSet(false, true)) {
                deliver(task)
            }
        }
        val mc = MessagesController.getInstance(account)
        for (input in unresolvedInputs) {
            val name = extractUsername(input)
            if (name == null) {
                synchronized(lock) { task.lastError = "unresolved target: " + input }
                addLog(task, "cannot resolve target: " + input)
                if (remaining.decrementAndGet() <= 0) runOnUi(finish)
                continue
            }
            mc.userNameResolver.resolve(name, Utilities.Callback<Long> { peerId ->
                if (peerId != null && peerId != 0L) {
                    synchronized(lock) {
                        val tr = task.targets.firstOrNull { it.input == input }
                        if (tr != null) {
                            tr.dialogId = peerId
                            tr.title = input
                        }
                    }
                } else {
                    synchronized(lock) { task.lastError = "unresolved target: " + input }
                    addLog(task, "cannot resolve target: " + input)
                }
                if (remaining.decrementAndGet() <= 0) runOnUi(finish)
            })
        }
        if (remaining.get() <= 0) runOnUi(finish)
        handler.postDelayed({
            if (!finished.get()) {
                addLog(task, "username resolution timeout -> sending to resolved targets")
                runOnUi(finish)
            }
        }, 8000L)
    }

    private fun tryResolveCached(tr: Target, account: Int): Boolean {
        val name = extractUsername(tr.input) ?: return false
        val mc = MessagesController.getInstance(account)
        val obj = mc.getUserOrChat(name) ?: return false
        tr.dialogId = when (obj) {
            is org.telegram.tgnet.TLRPC.User -> obj.id
            is org.telegram.tgnet.TLRPC.Chat -> -obj.id
            else -> return false
        }
        tr.title = tr.input
        return true
    }

    private fun deliver(task: Task) {
        val account = task.account
        val smh = SendMessagesHelper.getInstance(account)
        var sent = 0
        var failed = 0
        val failedTargets = ArrayList<String>()
        val targets = ArrayList(task.targets)
        for (tr in targets) {
            val dialogId = tr.dialogId
            if (dialogId == 0L) {
                failed++
                if (!failedTargets.contains(tr.input)) failedTargets.add(tr.input)
                continue
            }
            for (msg in task.messages) {
                try {
                    if ("text" == msg.type) {
                        val text = buildString {
                            append(msg.text)
                            if (task.signature.isNotBlank()) {
                                append("\n\n")
                                append(task.signature)
                            }
                        }
                        val p = SendMessagesHelper.SendMessageParams.of(text, dialogId)
                        p.notify = !task.silent
                        smh.sendMessage(p)
                        sent++
                    } else {
                        val f = File(msg.path)
                        if (!f.exists()) {
                            failed++
                            addLog(task, "media file missing: " + msg.path)
                            continue
                        }
                        val info = SendMessagesHelper.SendingMediaInfo()
                        info.path = msg.path
                        info.caption = if (task.signature.isNotBlank() && msg.text.isNotBlank())
                            msg.text + "\n\n" + task.signature
                        else if (task.signature.isNotBlank()) task.signature else msg.text
                        val infos = ArrayList<SendMessagesHelper.SendingMediaInfo>()
                        infos.add(info)
                        SendMessagesHelper.prepareSendingMedia(
                            AccountInstance.getInstance(account), infos, dialogId,
                            null, null, null, null,
                            false, false, null,
                            !task.silent, 0, 0, 0, false,
                            null, null, 0L, false, 0L, 0L, null
                        )
                        sent++
                    }
                } catch (t: Throwable) {
                    failed++
                    FileLog.e(t)
                }
            }
        }
        synchronized(lock) {
            task.sentCount += sent
            task.lastSent = System.currentTimeMillis()
            task.lastError = when {
                failedTargets.isNotEmpty() -> "unresolved: " + failedTargets.joinToString(", ")
                failed > 0 -> "failed: $failed"
                else -> ""
            }
            addLog(task, "sent $sent message(s) to ${targets.size} target(s)" + if (failed > 0) ", failed $failed" else "")
        }
        save()
    }

    // ---------- chat composer capture ----------

    /**
     * Convert a TLRPC.Message (sent in the composer chat) into a task Msg.
     * Text/webpage-only messages become text, anything with real media becomes
     * a media message resolved to its local file path.
     */
    fun msgFromTl(account: Int, m: org.telegram.tgnet.TLRPC.Message): Msg? {
        if (m == null) return null
        val media = m.media
        val isRealMedia = media != null &&
                media !is org.telegram.tgnet.TLRPC.TL_messageMediaEmpty &&
                media !is org.telegram.tgnet.TLRPC.TL_messageMediaWebPage
        val msg = Msg()
        msg.text = m.message ?: ""
        if (!isRealMedia) {
            if (msg.text.isBlank()) return null
            msg.type = "text"
            return msg
        }
        var path: String? = m.attachPath
        if (path.isNullOrEmpty() || !File(path).exists()) path = null
        if (path == null) {
            try {
                if (media!!.document != null) {
                    path = org.telegram.messenger.FileLoader.getInstance(account).getPathToAttach(media.document).absolutePath
                } else if (media.photo != null && media.photo.sizes.isNotEmpty()) {
                    path = org.telegram.messenger.FileLoader.getInstance(account).getPathToAttach(media.photo.sizes[media.photo.sizes.size - 1]).absolutePath
                }
            } catch (t: Throwable) {
                FileLog.e(t)
            }
        }
        if (path == null || !File(path).exists()) return null
        msg.type = "media"
        msg.path = path
        return msg
    }

    // ---------- composer capture (official quick-replies ChatActivity screen) ----------

    private const val FAKE_ID_START = 2_000_000_000

    @Volatile private var capturing = false
    private var captureAccount = 0
    private var captureShortcut = ""
    private val captureBuffer = ArrayList<Msg>()
    private val captureLock = Any()
    private var fakeId = FAKE_ID_START

    @JvmStatic
    fun isCapturing(): Boolean = capturing

    @JvmStatic
    fun beginCapture(taskId: Long, account: Int, shortcutName: String) {
        synchronized(captureLock) {
            captureBuffer.clear()
            captureAccount = account
            captureShortcut = shortcutName
            capturing = true
        }
    }

    @JvmStatic
    fun endCapture(): ArrayList<Msg> {
        val out = ArrayList<Msg>()
        synchronized(captureLock) {
            out.addAll(captureBuffer)
            captureBuffer.clear()
            capturing = false
        }
        return out
    }

    /**
     * Called from SendMessagesHelper.sendMessage while the auto-post composer is
     * open. Swallows the send, stores it as a task Msg and shows the message
     * bubble in the composer chat (same didReceiveNewMessages path as a normal
     * quick-reply send, without touching the network).
     */
    @JvmStatic
    fun captureSend(account: Int, p: SendMessagesHelper.SendMessageParams?): Boolean {
        if (!capturing || p == null) return false
        try {
            val msg = Msg()
            val text = p.message ?: ""
            val caption = p.caption ?: ""
            when {
                p.photo != null -> {
                    msg.type = "media"
                    msg.text = caption
                    msg.path = resolveMediaPath(account, p.photo, null, p.path) ?: ""
                    if (msg.path.isEmpty()) {
                        msg.type = "text"
                        msg.text = caption
                    }
                }
                p.document != null -> {
                    msg.type = "media"
                    msg.text = caption
                    msg.path = resolveMediaPath(account, null, p.document, p.path) ?: ""
                    if (msg.path.isEmpty()) {
                        msg.type = "text"
                        msg.text = caption
                    }
                }
                else -> {
                    msg.type = "text"
                    msg.text = if (text.isNotBlank()) text else caption
                }
            }
            if (msg.type == "text" && msg.text.isBlank()) {
                return true
            }
            synchronized(captureLock) {
                captureBuffer.add(msg)
            }
            showInComposer(account, p, msg)
        } catch (t: Throwable) {
            FileLog.e(t)
        }
        return true
    }

    private fun resolveMediaPath(account: Int, photo: org.telegram.tgnet.TLRPC.TL_photo?, doc: org.telegram.tgnet.TLRPC.TL_document?, path: String?): String? {
        if (!path.isNullOrEmpty() && !path.startsWith("http") && File(path).exists()) return path
        return try {
            if (doc != null) {
                org.telegram.messenger.FileLoader.getInstance(account).getPathToAttach(doc).absolutePath
            } else if (photo != null && photo.sizes.isNotEmpty()) {
                val loc = photo.sizes[photo.sizes.size - 1].location
                org.telegram.messenger.FileLoader.getInstance(account).getPathToAttach(loc, true).absolutePath
            } else null
        } catch (t: Throwable) {
            FileLog.e(t)
            null
        }
    }

    private fun showInComposer(account: Int, p: SendMessagesHelper.SendMessageParams, stored: Msg) {
        val myId = UserConfig.getInstance(account).getClientUserId()
        val m = org.telegram.tgnet.TLRPC.TL_message()
        synchronized(captureLock) { m.id = fakeId++ }
        m.date = (System.currentTimeMillis() / 1000L).toInt()
        m.dialog_id = myId.toLong()
        m.out = true
        m.unread = false
        m.flags = org.telegram.tgnet.TLRPC.MESSAGE_FLAG_HAS_FROM_ID or org.telegram.tgnet.TLRPC.MESSAGE_FLAG_HAS_MEDIA
        m.from_id = org.telegram.tgnet.TLRPC.TL_peerUser()
        m.from_id.user_id = myId
        m.peer_id = org.telegram.tgnet.TLRPC.TL_peerUser()
        m.peer_id.user_id = myId
        m.message = stored.text
        when {
            p.photo != null && "media" == stored.type -> {
                val media = org.telegram.tgnet.TLRPC.TL_messageMediaPhoto()
                media.flags = 3
                media.photo = p.photo
                m.media = media
            }
            p.document != null && "media" == stored.type -> {
                val media = org.telegram.tgnet.TLRPC.TL_messageMediaDocument()
                media.flags = 3
                media.document = p.document
                m.media = media
            }
            else -> m.media = org.telegram.tgnet.TLRPC.TL_messageMediaEmpty()
        }
        if (!stored.path.isNullOrEmpty()) m.attachPath = stored.path
        val shortcut = org.telegram.tgnet.TLRPC.TL_inputQuickReplyShortcut()
        synchronized(captureLock) { shortcut.shortcut = captureShortcut }
        m.quick_reply_shortcut = shortcut
        val mo = org.telegram.messenger.MessageObject(account, m, null as org.telegram.messenger.MessageObject?, true, true)
        AndroidUtilities.runOnUIThread {
            val arr = ArrayList<org.telegram.messenger.MessageObject>()
            arr.add(mo)
            MessagesController.getInstance(account).updateInterfaceWithMessages(myId.toLong(), arr, org.telegram.ui.ChatActivity.MODE_QUICK_REPLIES)
        }
    }

    // ---------- parsing helpers ----------

    fun extractUsername(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("https://")) s = s.substring(8)
        else if (s.startsWith("http://")) s = s.substring(7)
        if (s.startsWith("www.")) s = s.substring(4)
        if (s.startsWith("t.me/")) s = s.substring(5)
        else if (s.startsWith("telegram.me/")) s = s.substring(12)
        val slash = s.indexOf('/')
        if (slash > 0) s = s.substring(0, slash)
        if (s.startsWith("@")) s = s.substring(1)
        s = s.trim()
        if (s.isEmpty() || s.startsWith("+")) return null
        return if (Regex("^[A-Za-z0-9_]{3,64}$").matches(s)) s.lowercase() else null
    }

    fun parseDialogId(raw: String): Long {
        val s = raw.trim()
        return if (Regex("^-?[0-9]{6,}$").matches(s)) {
            try { s.toLong() } catch (t: Throwable) { 0L }
        } else 0L
    }

    fun copyUriToStorage(context: Context, uri: Uri, taskId: Long): Pair<String, String>? {
        return try {
            val resolver = context.contentResolver
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            var name = "media_${taskId}_${System.currentTimeMillis()}"
            val cursorName = try {
                val c = resolver.query(uri, null, null, null, null)
                c?.use {
                    val idx = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && it.moveToFirst()) it.getString(idx) else null
                }
            } catch (t: Throwable) { null }
            if (!cursorName.isNullOrBlank()) name += "_" + cursorName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            val out = File(mediaDir(), if (ext != null) "$name.$ext" else name)
            resolver.openInputStream(uri)?.use { input ->
                out.outputStream().use { output -> input.copyTo(output) }
            }
            Pair(out.absolutePath, mime)
        } catch (t: Throwable) {
            FileLog.e(t)
            null
        }
    }
}
