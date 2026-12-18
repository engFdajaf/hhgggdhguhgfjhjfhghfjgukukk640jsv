/*
    MoGram PRO — Auto-Posting task editor (native Telegram settings look).
    Sections: targets, messages (chat composer + manual), schedule
    (specific times with native pickers OR slider interval), options, save.
*/
package com.exteragram.messenger.preferences

import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.DatePicker
import android.widget.TimePicker
import com.exteragram.messenger.utils.MoGramAutoPost
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Calendar
import java.util.Date
import java.util.Locale

class AutoPostEditActivity(private val taskId: Long = 0) :
    BasePreferencesActivity() {

    private enum class Setting {
        EDIT_TARGETS, OPEN_CHAT,
        PICK_TIME, INTERVAL_VALUE, INTERVAL_UNIT, REPEATS,
        SIGNATURE, MISSED, ENABLED, SILENT, TEST, SAVE
    }

    private companion object {
        const val MSG_FIRST = 100
        const val TIME_FIRST = 300
        const val MODE_ID = 20

        private fun sid(s: Setting): Int = s.ordinal + 1
    }

    private var targets = ArrayList<String>()
    private val messages = ArrayList<MoGramAutoPost.Msg>()
    private val times = ArrayList<Long>()
    private var mode = "once"
    private var intervalValue = 15 // in current unit
    private var intervalUnit = 0 // 0=min 1=hour 2=day
    private var repeatsIndex = 0 // 0 = endless
    private val repeatsChoices = intArrayOf(0, 5, 10, 50, 100)
    private var silent = false
    private var enabled = true
    private var signature = ""
    private var missedAction = "send"

    override fun getTitle(): String =
        getString(if (taskId == 0L) R.string.MoGramAutoPostAddTask else R.string.MoGramAutoPostEditTitle)

    override fun onFragmentCreate(): Boolean {
        if (taskId != 0L) {
            MoGramAutoPost.getTask(taskId)?.let { t ->
                targets = ArrayList(t.targets.map { it.input })
                messages.addAll(t.messages)
                mode = t.mode
                times.addAll(t.times)
                silent = t.silent
                enabled = t.enabled
                signature = t.signature
                missedAction = t.missedAction
                val ms = t.intervalMs
                if (ms > 0) {
                    intervalUnit = if (ms >= 86_400_000L && ms % 86_400_000L == 0L) 2
                    else if (ms >= 3_600_000L && ms % 3_600_000L == 0L) 1 else 0
                    intervalValue = when (intervalUnit) {
                        1 -> (ms / 3_600_000L).toInt()
                        2 -> (ms / 86_400_000L).toInt()
                        else -> (ms / 60_000L).toInt()
                    }.coerceAtLeast(1)
                }
                val idx = repeatsChoices.indexOf(t.maxRuns)
                repeatsIndex = if (t.maxRuns > 0 && idx >= 0) idx else 0
            }
        }
        return super.onFragmentCreate()
    }

    private fun intervalMs(): Long {
        val mult = when (intervalUnit) { 1 -> 3_600_000L; 2 -> 86_400_000L; else -> 60_000L }
        return intervalValue.toLong() * mult
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val df = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())

        // ===== live status (existing tasks only) =====
        val liveTask = if (taskId != 0L) MoGramAutoPost.getTask(taskId) else null
        if (liveTask != null) {
            items.add(UItem.asHeader(getString(R.string.MoGramAutoPostStatusHeader)))
            if (liveTask.sentCount > 0) {
                items.add(UItem.asButton(0, R.drawable.msg_check_s, getString(R.string.MoGramAutoPostStatSent),
                    Integer.toString(liveTask.sentCount)))
            }
            if (liveTask.nextRun > 0) {
                items.add(UItem.asButton(0, R.drawable.msg_calendar, getString(R.string.MoGramAutoPostStatNext),
                    df.format(Date(liveTask.nextRun))))
            }
            if (liveTask.lastError.isNotBlank()) {
                val err = liveTask.lastError.trim()
                items.add(UItem.asButton(0, R.drawable.msg_warning, getString(R.string.MoGramAutoPostLastErr),
                    if (err.length > 40) err.substring(0, 40) + "…" else err))
            }
            items.add(UItem.asShadow(getString(R.string.MoGramAutoPostHeroDesc)))
        }

        // ===== targets =====
        items.add(UItem.asHeader(getString(R.string.MoGramAutoPostTargets)))
        items.add(uButton(Setting.EDIT_TARGETS, getString(R.string.MoGramAutoPostManageTargets),
            R.drawable.msg_channel,
            subtext = getString(R.string.MoGramAutoPostTargetsHint),
            prioritizeTitleOverValue = true))

        // ===== messages =====
        items.add(UItem.asHeader(getString(R.string.MoGramAutoPostMessages) + " (" + messages.size + ")"))
        items.add(uButton(Setting.OPEN_CHAT, getString(R.string.MoGramAutoPostOpenChat),
            R.drawable.msg_add,
            subtext = getString(R.string.MoGramAutoPostOpenChatSub)))
        for ((index, msg) in messages.withIndex()) {
            val preview = if ("text" == msg.type) {
                val p = msg.text.trim().lines().firstOrNull() ?: ""
                if (p.length > 36) p.substring(0, 36) + "…" else p
            } else {
                val n = msg.path.substringAfterLast('/')
                if (n.length > 36) n.substring(0, 36) + "…" else n
            }
            val icon = if ("text" == msg.type) R.drawable.msg_message else R.drawable.msg_media
            items.add(UItem.asButton(MSG_FIRST + index, icon, preview))
        }
        if (messages.isEmpty()) {
            items.add(UItem.asShadow(getString(R.string.MoGramAutoPostOpenChatHint)))
        } else {
            items.add(UItem.asShadow(getString(R.string.MoGramAutoPostDeleteMessageHint)))
        }

        // ===== schedule =====
        items.add(UItem.asHeader(getString(R.string.MoGramAutoPostSchedule)))
        val modeChoices = arrayOf(
            getString(R.string.MoGramAutoPostSpecificTime),
            getString(R.string.MoGramAutoPostIntervalMode))
        items.add(UItem.asSlideView(MODE_ID, modeChoices, if ("interval" == mode) 1 else 0) { chosen ->
            mode = if (chosen == 1) "interval" else "once"
            listView.adapter?.update(true)
        })
        if ("once" == mode) {
            items.add(uButton(Setting.PICK_TIME, getString(R.string.MoGramAutoPostPickTime),
                R.drawable.msg_calendar,
                subtext = getString(R.string.MoGramAutoPostPickTimeHint)))
            for ((index, time) in times.withIndex()) {
                items.add(UItem.asButton(TIME_FIRST + index, R.drawable.msg_calendar, df.format(Date(time))))
            }
            if (times.isEmpty()) {
                items.add(UItem.asShadow(getString(R.string.MoGramAutoPostNoTimes)))
            } else {
                items.add(UItem.asShadow(getString(R.string.MoGramAutoPostDeleteTimeHint)))
            }
        } else {
            items.add(UItem.asIntSlideView(
                0, 1, intervalValue, 240,
                { v -> v.toString() },
                { v -> intervalValue = v; listView.adapter?.update(false) }
            ))
            val unitChoices = arrayOf(
                getString(R.string.MoGramAutoPostMinutes),
                getString(R.string.MoGramAutoPostHours),
                getString(R.string.MoGramAutoPostDays))
            items.add(UItem.asSlideView(sid(Setting.INTERVAL_UNIT), unitChoices, intervalUnit) { chosen ->
                intervalUnit = chosen
                listView.adapter?.update(false)
            })
            val repeatChoices = arrayOf(
                getString(R.string.MoGramAutoPostRepeatEndless),
                "5", "10", "50", "100")
            items.add(UItem.asSlideView(sid(Setting.REPEATS), repeatChoices, repeatsIndex) { chosen ->
                repeatsIndex = chosen
                listView.adapter?.update(false)
            })
        }

        // ===== options =====
        items.add(UItem.asHeader(getString(R.string.MoGramAutoPostOptions)))
        items.add(uCheck(Setting.ENABLED, getString(R.string.MoGramAutoPostEnabledTask), enabled,
            icon = R.drawable.msg_notifications))
        items.add(uCheck(Setting.SILENT, getString(R.string.MoGramAutoPostSilent), silent,
            icon = R.drawable.msg_mute))
        items.add(uButton(Setting.SIGNATURE, getString(R.string.MoGramAutoPostSignature),
            R.drawable.msg_edit,
            value = signature.ifBlank { "—" },
            subtext = getString(R.string.MoGramAutoPostSignatureHint),
            prioritizeTitleOverValue = true))
        items.add(uButton(Setting.MISSED, getString(R.string.MoGramAutoPostMissed),
            R.drawable.menu_feature_hourglass,
            value = getString(if ("send" == missedAction) R.string.MoGramAutoPostMissedSend else R.string.MoGramAutoPostMissedSkip),
            subtext = getString(R.string.MoGramAutoPostMissedHint),
            prioritizeTitleOverValue = true))

        // ===== send / save =====
        items.add(uButton(Setting.TEST, getString(R.string.MoGramAutoPostSendNow),
            R.drawable.msg_send,
            subtext = getString(R.string.MoGramAutoPostSendNowHint)))
        val saveItem = UItem.asButton(sid(Setting.SAVE), R.drawable.msg_saved, getString(R.string.MoGramAutoPostSave))
        saveItem.accent = true
        items.add(saveItem)
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == sid(Setting.EDIT_TARGETS) -> showTargetsDialog()
            item.id == sid(Setting.OPEN_CHAT) -> startComposerCapture()
            item.id in MSG_FIRST until MSG_FIRST + messages.size -> {
                val index = item.id - MSG_FIRST
                confirmRemoveMessage(index)
            }
            item.id == sid(Setting.PICK_TIME) -> pickDateTime()
            item.id in TIME_FIRST until TIME_FIRST + times.size -> {
                val index = item.id - TIME_FIRST
                times.removeAt(index)
                listView.adapter?.update(true)
            }
            item.id == sid(Setting.SIGNATURE) -> showSignatureDialog()
            item.id == sid(Setting.MISSED) -> {
                missedAction = if ("send" == missedAction) "skip" else "send"
                listView.adapter?.update(true)
            }
            item.id == sid(Setting.ENABLED) -> {
                enabled = !enabled
                item.setChecked(enabled)
                listView.adapter?.update(false)
            }
            item.id == sid(Setting.SILENT) -> {
                silent = !silent
                item.setChecked(silent)
                listView.adapter?.update(false)
            }
            item.id == sid(Setting.TEST) -> sendTestNow()
            item.id == sid(Setting.SAVE) -> {
                if (saveTaskInternal() != 0L) {
                    showBulletin(getString(R.string.MoGramAutoPostSaved))
                    AndroidUtilities.runOnUIThread({ finishFragment() }, 400)
                }
            }
        }
    }

    // ---------- dialogs ----------

    private fun showTargetsDialog() {
        val activity = parentActivity ?: return
        val input = EditText(activity)
        input.setText(targets.joinToString("\n"))
        input.hint = "@username\nhttps://t.me/channel\n-1001234567890"
        input.minLines = 3
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 15f)
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack))
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint))
        input.background = null
        input.gravity = android.view.Gravity.TOP or android.view.Gravity.START
        val holder = LinearLayout(activity)
        holder.orientation = LinearLayout.VERTICAL
        val pad = AndroidUtilities.dp(20f)
        holder.setPadding(pad, pad / 2, pad, 0)
        holder.addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        AlertDialog.Builder(activity)
            .setTitle(getString(R.string.MoGramAutoPostManageTargets))
            .setView(holder)
            .setPositiveButton(getString(R.string.MoGramAutoPostSave)) { _, _ ->
                targets = ArrayList(input.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() })
                listView.adapter?.update(true)
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .show()
    }

    private fun showSignatureDialog() {
        val activity = parentActivity ?: return
        val input = EditText(activity)
        input.setText(signature)
        input.hint = "— your signature"
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 15f)
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack))
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint))
        input.background = null
        val holder = LinearLayout(activity)
        holder.orientation = LinearLayout.VERTICAL
        val pad = AndroidUtilities.dp(20f)
        holder.setPadding(pad, pad / 2, pad, 0)
        holder.addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        AlertDialog.Builder(activity)
            .setTitle(getString(R.string.MoGramAutoPostSignature))
            .setView(holder)
            .setPositiveButton(getString(R.string.MoGramAutoPostSave)) { _, _ ->
                signature = input.text.toString()
                listView.adapter?.update(true)
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .show()
    }

    private fun confirmRemoveMessage(index: Int) {
        val activity = parentActivity ?: return
        AlertDialog.Builder(activity)
            .setTitle(getString(R.string.MoGramAutoPostRemoveMessage))
            .setPositiveButton(getString(R.string.MoGramAutoPostDeleteTask)) { _, _ ->
                if (index < messages.size) messages.removeAt(index)
                listView.adapter?.update(true)
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .show()
    }

    private fun pickDateTime() {
        val context = context ?: return
        val cal = Calendar.getInstance()
        DatePickerDialog(context, { _: DatePicker, year: Int, month: Int, day: Int ->
            TimePickerDialog(context, { _: TimePicker, hour: Int, minute: Int ->
                val c = Calendar.getInstance()
                c.set(year, month, day, hour, minute, 0)
                c.set(Calendar.MILLISECOND, 0)
                times.add(c.timeInMillis)
                times.sort()
                listView.adapter?.update(true)
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    // ---------- chat composer capture (official quick-replies ChatActivity screen) ----------

    private fun composerShortcut(): String = getString(R.string.MoGramAutoPostComposerTitle)

    private fun startComposerCapture() {
        try {
            val myId = UserConfig.getInstance(currentAccount).getClientUserId()
            val args = Bundle()
            args.putInt("chatMode", ChatActivity.MODE_QUICK_REPLIES)
            args.putLong("user_id", myId)
            args.putString("quick_reply", composerShortcut())
            val chatActivity = ChatActivity(args)
            chatActivity.forceEmptyHistory()
            MoGramAutoPost.beginCapture(taskId, currentAccount, composerShortcut())
            presentFragment(chatActivity)
        } catch (t: Throwable) {
            org.telegram.messenger.FileLog.e(t)
            showBulletin(getString(R.string.MoGramAutoPostMediaError))
        }
    }

    private fun harvestCapture() {
        val captured = MoGramAutoPost.endCapture()
        if (captured.isNotEmpty()) {
            messages.addAll(captured)
            listView.adapter?.update(true)
            showBulletin(getString(R.string.MoGramAutoPostCaptured).replace("%d", captured.size.toString()))
        }
    }

    override fun onResume() {
        super.onResume()
        harvestCapture()
    }

    override fun onFragmentDestroy() {
        harvestCapture()
        super.onFragmentDestroy()
    }

    private fun showBulletin(text: String) {
        parentActivity?.let {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.chats_infotip, text).show()
        }
    }

    // ---------- save ----------

    private fun sendTestNow() {
        val id = saveTaskInternal()
        if (id != 0L) {
            MoGramAutoPost.sendNow(id)
            showBulletin(getString(R.string.MoGramAutoPostSendNowDone))
        }
    }

    private fun saveTask(): Long = saveTaskInternal()

    private fun saveTaskInternal(): Long {
        if (targets.isEmpty()) {
            showBulletin(getString(R.string.MoGramAutoPostNeedTargets))
            return 0
        }
        if (messages.isEmpty()) {
            showBulletin(getString(R.string.MoGramAutoPostNeedMessages))
            return 0
        }
        val interval = if ("interval" == mode) intervalMs() else 0L
        if ("once" == mode && times.isEmpty()) {
            showBulletin(getString(R.string.MoGramAutoPostNeedSchedule))
            return 0
        }
        if ("interval" == mode && interval <= 0) {
            showBulletin(getString(R.string.MoGramAutoPostNeedSchedule))
            return 0
        }

        if (!MoGramAutoPost.isMasterEnabled()) {
            MoGramAutoPost.setMasterEnabled(true)
        }
        val task = MoGramAutoPost.Task()
        task.id = if (taskId != 0L) taskId else MoGramAutoPost.newId()
        task.account = currentAccount
        task.enabled = enabled
        for (input in targets) {
            val t = MoGramAutoPost.Target()
            t.input = input
            t.dialogId = MoGramAutoPost.parseDialogId(input)
            task.targets.add(t)
        }
        task.messages = ArrayList(messages)
        task.mode = mode
        task.times = ArrayList(times)
        task.intervalMs = interval
        task.maxRuns = if ("interval" == mode) repeatsChoices[repeatsIndex] else 0
        task.silent = silent
        task.signature = signature
        task.missedAction = missedAction
        task.nextRun = 0

        MoGramAutoPost.putTask(task)
        return task.id
    }
}
