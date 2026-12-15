/*
    MoGram PRO — Auto-Posting main page (native Telegram settings look).
    Uses BasePreferencesActivity/UItem so it matches the rest of the app.
*/
package com.exteragram.messenger.preferences

import android.view.View
import com.exteragram.messenger.utils.MoGramAutoPost
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.Locale

class AutoPostActivity : BasePreferencesActivity() {

    private enum class Setting { MASTER, ADD_TASK }



    override fun getTitle(): String = getString(R.string.MoGramAutoPostTitle)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val tasks = MoGramAutoPost.getTasks()
        val df = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())

        items.add(UItem.asHeader(getString(R.string.MoGramAutoPostTitle)))
        items.add(uCheck(Setting.MASTER, getString(R.string.MoGramAutoPostMaster), MoGramAutoPost.isMasterEnabled(),
            subtext = getString(R.string.MoGramAutoPostMasterHint)))
        items.add(UItem.asShadow(getString(R.string.MoGramAutoPostHeroDesc)))

        items.add(UItem.asHeader(getString(R.string.MoGramAutoPostTasks) + " (" + tasks.size + ")"))
        for ((index, task) in tasks.withIndex()) {
            val status = getString(if (task.enabled) R.string.MoGramAutoPostStatusOn else R.string.MoGramAutoPostStatusOff)
            val sub = (if (task.enabled) "● " else "○ ") + status + "  •  " +
                    AutoPostActivity.scheduleDescription(task, df)
            val item = UItem.asButtonWithSubtext(TASK_FIRST + index, 0, AutoPostActivity.taskPreviewTitle(task), sub, 0, 0)
            item.accent = task.enabled
            items.add(item)
        }
        items.add(UItem.asButton(Setting.ADD_TASK.ordinal + 1, "＋  " + getString(R.string.MoGramAutoPostAddTask)))
        items.add(UItem.asShadow(getString(R.string.MoGramAutoPostEmpty)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == Setting.MASTER.ordinal + 1 ->
                toggleBooleanSettingAndRefresh(item) { value -> MoGramAutoPost.setMasterEnabled(value) }
            item.id == Setting.ADD_TASK.ordinal + 1 ->
                presentFragment(AutoPostEditActivity(0))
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
        val builder = org.telegram.ui.ActionBar.AlertDialog.Builder(activity)
        builder.setTitle(getString(R.string.MoGramAutoPostDeleteTask))
        builder.setMessage(getString(R.string.MoGramAutoPostDeleteConfirm))
        builder.setPositiveButton(getString(R.string.MoGramAutoPostDeleteTask)) { _, _ ->
            MoGramAutoPost.deleteTask(task.id)
            listView.adapter?.update(true)
        }
        builder.setNegativeButton(getString(R.string.Cancel), null)
        builder.show()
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
