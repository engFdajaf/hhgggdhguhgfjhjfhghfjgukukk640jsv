/*
    MoGram PRO — Auto-posting main page (native Telegram settings look).
    Uses BasePreferencesActivity/UItem so it matches the rest of the app.
*/
package com.exteragram.messenger.preferences

import android.view.View
import com.exteragram.messenger.utils.MoGramAutoPost
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.Locale

class AutoPostActivity : BasePreferencesActivity() {

    private enum class Setting { MASTER, ADD_TASK, STAT_ACTIVE, STAT_NEXT, STAT_SENT }

    override fun getTitle(): String = getString(R.string.MoGramAutoPostTitle)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val tasks = MoGramAutoPost.getTasks()
        val df = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
        val master = MoGramAutoPost.isMasterEnabled()
        val activeCount = tasks.count { it.enabled }

        items.add(UItem.asHeader(getString(R.string.MoGramAutoPostTitle)))
        items.add(uCheck(Setting.MASTER, getString(R.string.MoGramAutoPostMaster), master,
            subtext = getString(R.string.MoGramAutoPostMasterHint)))
        items.add(UItem.asShadow(getString(R.string.MoGramAutoPostHeroDesc)))

        items.add(UItem.asHeader(getString(R.string.MoGramAutoPostStatusHeader)))
        val activeItem = uButton(Setting.STAT_ACTIVE, getString(R.string.MoGramAutoPostStatActive),
            R.drawable.msg_repeat,
            value = LocaleController.formatString(
                R.string.MoGramAutoPostStatOfFmt, activeCount, tasks.size))
        items.add(activeItem)
        val nextRun = tasks.filter { it.enabled && it.nextRun > 0 }.minOfOrNull { it.nextRun } ?: 0
        val nextValue = when {
            !master -> getString(R.string.MoGramAutoPostMasterPausedValue)
            nextRun > 0 -> df.format(Date(nextRun))
            else -> "—"
        }
        items.add(uButton(Setting.STAT_NEXT, getString(R.string.MoGramAutoPostStatNext),
            R.drawable.msg_calendar, value = nextValue))
        items.add(uButton(Setting.STAT_SENT, getString(R.string.MoGramAutoPostStatSent),
            R.drawable.msg_check_s,
            value = Integer.toString(tasks.sumOf { it.sentCount })))
        if (!master && tasks.isNotEmpty()) {
            items.add(UItem.asShadow(getString(R.string.MoGramAutoPostMasterOffNote)))
        }

        items.add(UItem.asHeader(getString(R.string.MoGramAutoPostTasks) + " (" + tasks.size + ")"))
        for ((index, task) in tasks.withIndex()) {
            val status = getString(if (task.enabled) R.string.MoGramAutoPostStatusOn else R.string.MoGramAutoPostStatusOff)
            val parts = ArrayList<String>()
            parts.add(status)
            parts.add(AutoPostActivity.scheduleDescription(task, df))
            if (task.enabled && task.nextRun > 0) {
                parts.add(LocaleController.formatString(R.string.MoGramAutoPostTaskNextFmt, df.format(Date(task.nextRun))))
            }
            if (task.sentCount > 0) {
                parts.add(LocaleController.formatString(R.string.MoGramAutoPostTaskSentFmt, task.sentCount))
            }
            if (task.maxRuns > 0) {
                parts.add(LocaleController.formatString(R.string.MoGramAutoPostTaskRunsFmt, task.runsDone, task.maxRuns))
            }
            if (task.lastError.isNotBlank()) {
                val err = task.lastError.trim()
                parts.add(LocaleController.formatString(
                    R.string.MoGramAutoPostTaskErrFmt,
                    if (err.length > 48) err.substring(0, 48) + "…" else err))
            }
            val item = UItem.asButtonWithSubtext(
                TASK_FIRST + index, 0,
                AutoPostActivity.taskPreviewTitle(task),
                parts.joinToString("  •  "), 0, 0)
            item.accent = task.enabled
            items.add(item)
        }
        val addTaskItem = UItem.asButton(Setting.ADD_TASK.ordinal + 1, R.drawable.msg_add, getString(R.string.MoGramAutoPostAddTask))
        addTaskItem.accent = true
        items.add(addTaskItem)
        if (tasks.isEmpty()) {
            items.add(UItem.asShadow(getString(R.string.MoGramAutoPostEmpty)))
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == Setting.MASTER.ordinal + 1 ->
                toggleBooleanSettingAndRefresh(item) { value -> MoGramAutoPost.setMasterEnabled(value) }
            item.id == Setting.ADD_TASK.ordinal + 1 ->
                presentFragment(AutoPostEditActivity(0))
            item.id == Setting.STAT_ACTIVE.ordinal + 1 ||
                    item.id == Setting.STAT_NEXT.ordinal + 1 ||
                    item.id == Setting.STAT_SENT.ordinal + 1 ->
                listView.adapter.update(true)
            item.id >= TASK_FIRST -> {
                val task = MoGramAutoPost.getTasks().getOrNull(item.id - TASK_FIRST)
                task?.let { presentFragment(AutoPostEditActivity(it.id)) }
            }
        }
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        if (item.id < TASK_FIRST) return super.onLongClick(item, view, position, x, y)
        val task = MoGramAutoPost.getTasks().getOrNull(item.id - TASK_FIRST) ?: return false
        val activity = parentActivity ?: return false
        val options = arrayOf(
            getString(if (task.enabled) R.string.MoGramAutoPostTaskDisable else R.string.MoGramAutoPostTaskEnable),
            getString(R.string.MoGramAutoPostDeleteTask))
        android.app.AlertDialog.Builder(activity)
            .setTitle(AutoPostActivity.taskPreviewTitle(task))
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        task.enabled = !task.enabled
                        MoGramAutoPost.putTask(task)
                        AndroidUtilities.runOnUIThread {
                            BulletinFactory.of(this@AutoPostActivity).createSimpleBulletin(
                                R.raw.info,
                                getString(R.string.MoGramAutoPostTaskToggled)
                            ).show()
                            listView.adapter?.update(true)
                        }
                    }
                    1 -> {
                        val builder = org.telegram.ui.ActionBar.AlertDialog.Builder(activity)
                        builder.setTitle(getString(R.string.MoGramAutoPostDeleteTask))
                        builder.setMessage(getString(R.string.MoGramAutoPostDeleteConfirm))
                        builder.setPositiveButton(getString(R.string.MoGramAutoPostDeleteTask)) { _, _ ->
                            MoGramAutoPost.deleteTask(task.id)
                            listView.adapter?.update(true)
                        }
                        builder.setNegativeButton(getString(R.string.Cancel), null)
                        builder.show()
                    }
                }
            }
            .show()
        return true
    }

    companion object {
        private const val TASK_FIRST = 100

        fun taskPreviewTitle(task: MoGramAutoPost.Task): String {
            for (m in task.messages) {
                if ("text" == m.type && m.text.isNotBlank()) {
                    val line = m.text.trim().lines().first()
                    return if (line.length > 40) line.substring(0, 40) + "…" else line
                }
            }
            for (m in task.messages) {
                if ("media" == m.type) {
                    val n = m.path.substringAfterLast('/')
                    return if (n.length > 40) n.substring(0, 40) + "…" else n
                }
            }
            return "…"
        }

        fun scheduleDescription(task: MoGramAutoPost.Task, df: SimpleDateFormat): String {
            val sb = StringBuilder()
            sb.append(task.targets.size).append(" ")
                    .append(getString(R.string.MoGramAutoPostTargetsShort))
            sb.append("  •  ")
            if ("once" == task.mode && task.times.isNotEmpty()) {
                sb.append(getString(R.string.MoGramAutoPostOnceAt)).append(" ")
                sb.append(df.format(Date(task.times.minOrNull() ?: 0)))
                if (task.times.size > 1) sb.append(" (+").append(task.times.size - 1).append(")")
            } else if ("interval" == task.mode && task.intervalMs > 0) {
                val mins = task.intervalMs / 60000L
                val label = if (mins % (60L * 24L) == 0L && mins >= 60L * 24L)
                    getString(R.string.MoGramAutoPostDays)
                else if (mins % 60L == 0L && mins >= 60L)
                    getString(R.string.MoGramAutoPostHours)
                else
                    getString(R.string.MoGramAutoPostMinutes)
                sb.append(getString(R.string.MoGramAutoPostEvery)).append(" ")
                        .append(mins).append(" ").append(label)
                if (task.maxRuns > 0) sb.append(" ×").append(task.maxRuns)
            } else {
                sb.append(getString(R.string.MoGramAutoPostNoSchedule))
            }
            return sb.toString()
        }
    }
}
