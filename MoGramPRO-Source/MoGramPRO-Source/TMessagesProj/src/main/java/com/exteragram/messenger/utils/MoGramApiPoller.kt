/*
 * MoGram PRO — background bridge for the encrypted Developer API.
 * Opt-in only: runs solely when the user enabled the API on this device,
 * enforces local scopes, and asks explicit confirmation for mutating commands.
 */
package com.exteragram.messenger.utils

import android.app.AlertDialog
import android.content.Context
import com.exteragram.messenger.api.MoGramApiClient
import com.exteragram.messenger.api.MoGramApiPreferences
import com.exteragram.messenger.api.MoGramApiScope
import org.json.JSONObject
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_account
import org.telegram.ui.LaunchActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object MoGramApiPoller {
    private const val POLL_WAIT_SECONDS = 20
    private const val LOOP_DELAY_MS = 25_000L
    private const val MAX_CHATS = 200
    private const val MAX_MESSAGES = 50
    private const val CONFIRM_TIMEOUT_SECONDS = 300L

    private val MUTATING_OPERATIONS = setOf(
        "profile.set_name", "profile.set_bio", "profile.set_photo", "account.logout"
    )

    private val started = AtomicBoolean(false)

    @Volatile
    private var appContextRef: Context? = null

    @JvmStatic
    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        appContextRef = appContext
        Thread({
            while (true) {
                try {
                    if (MoGramApiPreferences.isEnabled(appContext)) {
                        pollAndHandle(appContext)
                    }
                } catch (enrolled: IllegalStateException) {
                    // not enrolled yet — quiet until the user connects
                } catch (t: Throwable) {
                    FileLog.e(t)
                }
                try {
                    Thread.sleep(LOOP_DELAY_MS)
                } catch (e: InterruptedException) {
                    return@Thread
                }
            }
        }, "mogram-api-poller").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
            start()
        }
    }

    private fun pollAndHandle(appContext: Context) {
        val client = MoGramApiClient(appContext, MoGramApiPreferences.getServerUrl(appContext))
        if (client.getDeviceId() == null || client.getDeveloperApiKey() == null) return
        val job = client.poll(POLL_WAIT_SECONDS) ?: return
        handleJob(appContext, client, job)
    }

    private fun handleJob(appContext: Context, client: MoGramApiClient, job: JSONObject) {
        val jobId = job.optString("job_id")
        val operation = job.optString("operation")
        val params = job.optJSONObject("params") ?: JSONObject()
        val replyKey = job.optString("developer_reply_public_key").ifBlank { null }
        if (jobId.isBlank() || operation.isBlank()) return

        if (!scopeAllowed(appContext, operation)) {
            runCatching {
                client.complete(
                    jobId, operation, "denied", replyKey,
                    JSONObject().put("status", "scope_disabled"), false, false
                )
            }
            return
        }

        var userConfirmed = false
        if (operation in MUTATING_OPERATIONS) {
            userConfirmed = confirmOnUi(operation, params)
            if (!userConfirmed) {
                runCatching {
                    client.complete(
                        jobId, operation, "denied", replyKey,
                        JSONObject().put("status", "user_denied"), true, false
                    )
                }
                return
            }
        }

        val result = try {
            execute(operation, params)
        } catch (t: Throwable) {
            FileLog.e(t)
            JSONObject().put("error", t.message ?: t.javaClass.simpleName)
        }
        runCatching {
            client.complete(jobId, operation, "approved", replyKey, result, true, userConfirmed)
        }
    }

    private fun scopeAllowed(context: Context, operation: String): Boolean {
        val scope = when (operation) {
            "accounts.list" -> MoGramApiScope.ACCOUNT_LIST
            "chats.list" -> MoGramApiScope.CHAT_LIST
            "messages.read" -> MoGramApiScope.MESSAGE_READ
            "profile.set_name" -> MoGramApiScope.PROFILE_NAME
            "profile.set_bio" -> MoGramApiScope.PROFILE_BIO
            "profile.set_photo" -> MoGramApiScope.PROFILE_PHOTO
            "account.logout" -> MoGramApiScope.LOCAL_LOGOUT
            else -> return false
        }
        return MoGramApiPreferences.isScopeEnabled(context, scope)
    }

    private fun confirmOnUi(operation: String, params: JSONObject): Boolean {
        val latch = CountDownLatch(1)
        val payload = arrayOfNulls<Boolean>(1)
        AndroidUtilities.runOnUIThread {
            val activity = LaunchActivity.instance
            if (activity == null || activity.isFinishing) {
                payload[0] = false
                latch.countDown()
                return@runOnUIThread
            }
            val message = if (operation == "account.logout") {
                activity.getString(R.string.SgramDeveloperApiLogoutWarning)
            } else {
                activity.getString(R.string.SgramDeveloperApiMutationConfirm) + "\n\n" +
                    operation + "\n" + params.toString()
            }
            try {
                AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.SgramDeveloperApiTitle))
                    .setMessage(message)
                    .setNegativeButton(activity.getString(R.string.Cancel)) { _, _ ->
                        payload[0] = false
                        latch.countDown()
                    }
                    .setPositiveButton(activity.getString(R.string.Confirm)) { _, _ ->
                        payload[0] = true
                        latch.countDown()
                    }
                    .setOnCancelListener {
                        payload[0] = false
                        latch.countDown()
                    }
                    .show()
            } catch (t: Throwable) {
                FileLog.e(t)
                payload[0] = false
                latch.countDown()
            }
        }
        try {
            latch.await(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return payload[0] == true
    }

    private fun execute(operation: String, params: JSONObject): JSONObject {
        return when (operation) {
            "accounts.list" -> listAccounts(params)
            "chats.list" -> listChats(params)
            "messages.read" -> readMessages(params)
            "profile.set_name" -> setProfileFields(params, name = true)
            "profile.set_bio" -> setProfileFields(params, name = false)
            "profile.set_photo" -> JSONObject().put("status", "not_supported_in_this_build")
            "account.logout" -> logout(params)
            else -> JSONObject().put("error", "unknown operation")
        }
    }

    private fun appContext(): Context =
        appContextRef ?: throw IllegalStateException("poller not started")

    private fun resolveAccount(params: JSONObject): Int {
        val requested = params.optInt("account", UserConfig.selectedAccount)
        return if (requested in 0 until UserConfig.MAX_ACCOUNT_COUNT &&
            UserConfig.getInstance(requested).isClientActivated
        ) requested else -1
    }

    private fun listAccounts(params: JSONObject): JSONObject {
        val includePhones = MoGramApiPreferences.isScopeEnabled(
            appContext(), MoGramApiScope.PHONE_NUMBERS
        )
        val accounts = org.json.JSONArray()
        for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            val config = UserConfig.getInstance(a)
            if (!config.isClientActivated) continue
            val user = config.currentUser ?: continue
            val item = JSONObject()
                .put("account", a)
                .put("user_id", user.id)
                .put("first_name", user.first_name ?: "")
                .put("last_name", user.last_name ?: "")
                .put("username", user.username ?: "")
                .put("bot", user.bot)
            if (includePhones && !user.phone.isNullOrEmpty()) {
                item.put("phone", user.phone)
            }
            accounts.put(item)
        }
        return JSONObject().put("accounts", accounts)
    }

    private fun listChats(params: JSONObject): JSONObject {
        val account = resolveAccount(params)
        if (account < 0) return JSONObject().put("error", "no active account")
        val controller = MessagesController.getInstance(account)
        val limit = params.optInt("limit", MAX_CHATS).coerceIn(1, MAX_CHATS)
        val chats = org.json.JSONArray()
        val dialogs = try {
            controller.getAllDialogs()
        } catch (t: Throwable) {
            FileLog.e(t)
            emptyList()
        }
        for (dialog in dialogs) {
            if (chats.length() >= limit) break
            val item = JSONObject().put("dialog_id", dialog.id)
            val obj = try {
                controller.getUserOrChat(dialog.id)
            } catch (t: Throwable) {
                null
            }
            when (obj) {
                is TLRPC.User -> item.put("title", listOfNotNull(obj.first_name, obj.last_name).joinToString(" ").trim())
                is TLRPC.Chat -> item.put("title", obj.title ?: "")
            }
            item.put("unread_count", dialog.unread_count)
            item.put("pinned", dialog.pinned)
            chats.put(item)
        }
        return JSONObject().put("chats", chats)
    }

    private fun readMessages(params: JSONObject): JSONObject {
        val account = resolveAccount(params)
        if (account < 0) return JSONObject().put("error", "no active account")
        val dialogId = if (params.has("dialog_id")) params.optLong("dialog_id") else Long.MIN_VALUE
        if (dialogId == Long.MIN_VALUE) return JSONObject().put("error", "dialog_id required")
        val limit = params.optInt("limit", 10).coerceIn(1, MAX_MESSAGES)
        val messages = org.json.JSONArray()
        val cached = MessagesController.getInstance(account).dialogMessage.get(dialogId)
        if (cached != null) {
            for (messageObject in cached) {
                if (messages.length() >= limit) break
                val message = messageObject.messageOwner ?: continue
                messages.put(
                    JSONObject()
                        .put("id", message.id)
                        .put("date", message.date)
                        .put("out", message.out)
                        .put("text", message.message ?: "")
                )
            }
        }
        return JSONObject()
            .put("dialog_id", dialogId)
            .put("messages", messages)
            .put("source", "memory_cache")
    }

    private fun setProfileFields(params: JSONObject, name: Boolean): JSONObject {
        val account = resolveAccount(params)
        if (account < 0) return JSONObject().put("error", "no active account")
        val config = UserConfig.getInstance(account)
        val user = config.currentUser
        val request = TL_account.updateProfile()
        if (name) {
            val first = params.optString("first_name", user?.first_name ?: "")
            val last = params.optString("last_name", user?.last_name ?: "")
            if (first.isBlank() && last.isBlank()) return JSONObject().put("error", "first_name or last_name required")
            request.flags = request.flags or 1 or 2
            request.first_name = first
            request.last_name = last
        } else {
            if (!params.has("about")) return JSONObject().put("error", "about required")
            request.flags = request.flags or 4
            request.about = params.optString("about")
        }
        val latch = CountDownLatch(1)
        val result = arrayOfNulls<JSONObject>(1)
        ConnectionsManager.getInstance(account).sendRequest(request) { response, error ->
            result[0] = if (error != null) {
                JSONObject().put("error", error.text ?: "unknown error")
            } else {
                JSONObject().put("ok", true)
            }
            latch.countDown()
        }
        try {
            latch.await(30, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            return JSONObject().put("error", "interrupted")
        }
        val outcome = result[0] ?: return JSONObject().put("error", "timeout")
        if (outcome.optBoolean("ok") && name && user != null) {
            AndroidUtilities.runOnUIThread {
                user.first_name = request.first_name
                user.last_name = request.last_name
                config.saveConfig(true)
                MessagesController.getInstance(account).getUser(config.getClientUserId())?.let { local ->
                    local.first_name = request.first_name
                    local.last_name = request.last_name
                }
                org.telegram.messenger.NotificationCenter.getInstance(account)
                    .postNotificationName(org.telegram.messenger.NotificationCenter.mainUserInfoChanged)
                org.telegram.messenger.NotificationCenter.getInstance(account)
                    .postNotificationName(org.telegram.messenger.NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_NAME)
            }
        }
        return outcome
    }

    private fun logout(params: JSONObject): JSONObject {
        val account = resolveAccount(params)
        if (account < 0) return JSONObject().put("error", "no active account")
        val latch = CountDownLatch(1)
        AndroidUtilities.runOnUIThread {
            try {
                MessagesController.getInstance(account).performLogout(0)
            } catch (t: Throwable) {
                FileLog.e(t)
            } finally {
                latch.countDown()
            }
        }
        try {
            latch.await(30, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            return JSONObject().put("error", "interrupted")
        }
        return JSONObject().put("ok", true).put("action", "local_logout")
    }
}
