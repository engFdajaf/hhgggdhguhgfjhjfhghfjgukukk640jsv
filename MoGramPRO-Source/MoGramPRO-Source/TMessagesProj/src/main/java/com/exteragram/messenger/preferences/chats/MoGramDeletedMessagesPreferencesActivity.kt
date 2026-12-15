package com.exteragram.messenger.preferences.chats

import android.app.AlertDialog
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import com.exteragram.messenger.utils.MoGramDeletedMessageHistory
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.ArrayList

class MoGramDeletedMessagesPreferencesActivity : BasePreferencesActivity() {
    private var entries: List<MoGramDeletedMessageHistory.Entry> = emptyList()

    override fun getTitle(): String = getString(R.string.MoGramDeletedHistoryTitle)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        entries = MoGramDeletedMessageHistory.entries()
        items.add(UItem.asHeader(getString(R.string.MoGramDeletedHistoryTitle)))
        items.add(uCheck(1, getString(R.string.MoGramDeletedHistoryEnabled), MoGramDeletedMessageHistory.isEnabled()))
        items.add(UItem.asShadow(getString(R.string.MoGramDeletedHistoryInfo)))
        if (entries.isNotEmpty()) {
            items.add(uButton(100, getString(R.string.MoGramDeletedHistoryClear), icon = R.drawable.msg_delete, red = true))
            entries.forEachIndexed { index, entry ->
                val preview = entry.text.ifBlank { getString(R.string.MoGramDeletedHistoryAttachmentOnly) }
                items.add(uButton(10_000 + index, "#${entry.messageId} · ${entry.dialogId}", subtext = preview))
            }
        } else {
            items.add(UItem.asShadow(getString(R.string.MoGramDeletedHistoryEmpty)))
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == 1 -> toggleBooleanSettingAndRefresh(item, MoGramDeletedMessageHistory::setEnabled)
            item.id == 100 -> confirmClear()
            item.id >= 10_000 -> showEntry(item.id - 10_000)
        }
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        val index = item.id - 10_000
        if (index !in entries.indices) return super.onLongClick(item, view, position, x, y)
        AlertDialog.Builder(context)
            .setTitle(R.string.MoGramDeletedHistoryDeleteTitle)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.Delete) { _, _ ->
                MoGramDeletedMessageHistory.delete(entries[index].id)
                listView.adapter?.update(true)
            }
            .show()
        return true
    }

    private fun showEntry(index: Int) {
        if (index !in entries.indices) return
        val entry = entries[index]
        val content = buildString {
            append(entry.text.ifBlank { getString(R.string.MoGramDeletedHistoryAttachmentOnly) })
            append("\n\n")
            append(LocaleController.formatString(R.string.MoGramDeletedHistoryDialogId, entry.dialogId))
            append("\n")
            append(LocaleController.formatString(R.string.MoGramDeletedHistoryMessageId, entry.messageId))
            if (entry.hasAttachment) {
                append("\n")
                append(getString(R.string.MoGramDeletedHistoryAttachmentNotSaved))
            }
        }
        AlertDialog.Builder(context)
            .setTitle(getString(R.string.MoGramDeletedHistoryItemTitle))
            .setMessage(content)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun confirmClear() {
        AlertDialog.Builder(context)
            .setTitle(R.string.MoGramDeletedHistoryClearTitle)
            .setMessage(R.string.MoGramDeletedHistoryClearInfo)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.Delete) { _, _ ->
                MoGramDeletedMessageHistory.clear()
                listView.adapter?.update(true)
            }
            .show()
    }
}
