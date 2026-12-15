package com.exteragram.messenger.preferences.chats

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import com.exteragram.messenger.utils.MoGramDeletedMessageHistory
import com.exteragram.messenger.utils.MoGramMessageHistoryStore
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.DialogsActivity
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.text.DateFormat
import java.util.ArrayList
import java.util.Date

class MoGramMessageHistoryPreferencesActivity : BasePreferencesActivity() {
    private object Row {
        const val DELETED = 1
        const val EDITED = 2
        const val EXCLUSIONS = 3
        const val MEDIA = 4
        const val ATTACHMENTS = 5
        const val STORAGE_LIMIT = 6
        const val READ_HISTORY = 7
        const val LAST_SEEN = 8
        const val VIEW_DELETED = 9
        const val VIEW_EDITED = 10
        const val VIEW_READ = 11
        const val VIEW_LAST_SEEN = 12
    }

    override fun getTitle(): String = getString(R.string.MoGramHistoryTitle)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asHeader(getString(R.string.MoGramHistoryMessagesSection)))
        items.add(uCheck(Row.DELETED, getString(R.string.MoGramHistoryDeleted), MoGramDeletedMessageHistory.isEnabled()))
        items.add(uButton(Row.VIEW_DELETED, getString(R.string.MoGramHistoryViewDeleted)))
        items.add(uCheck(Row.EDITED, getString(R.string.MoGramHistoryEdited), MoGramMessageHistoryStore.isEditedEnabled()))
        items.add(uButton(Row.VIEW_EDITED, getString(R.string.MoGramHistoryViewEdited)))
        items.add(uButton(Row.EXCLUSIONS, getString(R.string.MoGramHistoryExclusions), subtext = getString(R.string.MoGramHistoryExclusionsInfo)))

        items.add(UItem.asHeader(getString(R.string.MoGramHistoryMediaSection)))
        items.add(uCheck(Row.MEDIA, getString(R.string.MoGramHistorySaveMedia), MoGramMessageHistoryStore.isMediaEnabled()))
        val count = MoGramMessageHistoryStore.attachmentCount()
        val sizeMb = MoGramMessageHistoryStore.attachmentBytes() / (1024L * 1024L)
        items.add(uButton(Row.ATTACHMENTS, getString(R.string.MoGramHistoryAttachments), subtext = "$count · ${sizeMb} MB\n${MoGramMessageHistoryStore.attachmentDirectory().absolutePath}"))
        items.add(uButton(Row.STORAGE_LIMIT, getString(R.string.MoGramHistoryStorageLimit), subtext = storageLimitLabel()))

        items.add(UItem.asHeader(getString(R.string.MoGramHistoryActivitySection)))
        items.add(uCheck(Row.READ_HISTORY, getString(R.string.MoGramHistoryRead), MoGramMessageHistoryStore.isReadEnabled()))
        items.add(uButton(Row.VIEW_READ, getString(R.string.MoGramHistoryViewRead)))
        items.add(uCheck(Row.LAST_SEEN, getString(R.string.MoGramHistoryLastSeen), MoGramMessageHistoryStore.isLastSeenEnabled()))
        items.add(uButton(Row.VIEW_LAST_SEEN, getString(R.string.MoGramHistoryViewLastSeen)))
        items.add(UItem.asShadow(getString(R.string.MoGramHistoryLimitations)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            Row.DELETED -> toggleBooleanSettingAndRefresh(item, MoGramDeletedMessageHistory::setEnabled)
            Row.VIEW_DELETED -> showDeletedHistory()
            Row.EDITED -> toggleBooleanSettingAndRefresh(item, MoGramMessageHistoryStore::setEditedEnabled)
            Row.VIEW_EDITED -> showEditedHistory()
            Row.EXCLUSIONS -> openExclusionsPicker()
            Row.MEDIA -> toggleBooleanSettingAndRefresh(item, MoGramMessageHistoryStore::setMediaEnabled)
            Row.ATTACHMENTS -> showAttachmentsLocation()
            Row.STORAGE_LIMIT -> chooseStorageLimit()
            Row.READ_HISTORY -> toggleBooleanSettingAndRefresh(item, MoGramMessageHistoryStore::setReadEnabled)
            Row.VIEW_READ -> showReadHistory()
            Row.LAST_SEEN -> toggleBooleanSettingAndRefresh(item, MoGramMessageHistoryStore::setLastSeenEnabled)
            Row.VIEW_LAST_SEEN -> showLastSeenHistory()
        }
    }

    private fun storageLimitLabel(): String = when (MoGramMessageHistoryStore.storageLimitMb()) {
        300 -> getString(R.string.MoGramHistoryLimit300Mb)
        1024 -> getString(R.string.MoGramHistoryLimit1Gb)
        2048 -> getString(R.string.MoGramHistoryLimit2Gb)
        5120 -> getString(R.string.MoGramHistoryLimit5Gb)
        16384 -> getString(R.string.MoGramHistoryLimit16Gb)
        else -> getString(R.string.MoGramHistoryLimitUnlimited)
    }

    private fun chooseStorageLimit() {
        val values = intArrayOf(300, 1024, 2048, 5120, 16384, 0)
        val labels = arrayOf(
            getString(R.string.MoGramHistoryLimit300Mb), getString(R.string.MoGramHistoryLimit1Gb),
            getString(R.string.MoGramHistoryLimit2Gb), getString(R.string.MoGramHistoryLimit5Gb),
            getString(R.string.MoGramHistoryLimit16Gb), getString(R.string.MoGramHistoryLimitUnlimited)
        )
        AlertDialog.Builder(context)
            .setTitle(R.string.MoGramHistoryStorageLimit)
            .setItems(labels) { _, which ->
                MoGramMessageHistoryStore.setStorageLimitMb(values[which])
                listView.adapter?.update(true)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showAttachmentsLocation() {
        AlertDialog.Builder(context)
            .setTitle(R.string.MoGramHistoryAttachments)
            .setMessage(LocaleController.formatString(R.string.MoGramHistoryAttachmentsLocation, MoGramMessageHistoryStore.attachmentDirectory().absolutePath))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun openExclusionsPicker() {
        val excluded = MoGramMessageHistoryStore.excludedDialogs().sorted()
        val labels = excluded.map { id ->
            val name = DialogObject.getName(UserConfig.selectedAccount, id).ifBlank {
                LocaleController.formatString(R.string.MoGramHistoryUnknownDialog, if (id < 0) -id else id)
            }
            "$name  ·  $id"
        }.toTypedArray()
        val builder = AlertDialog.Builder(context)
            .setTitle(R.string.MoGramHistoryExclusions)
        if (labels.isEmpty()) {
            builder.setMessage(R.string.MoGramHistoryExcludedEmpty)
        } else {
            builder.setItems(labels) { _, which ->
                val dialogId = excluded[which]
                AlertDialog.Builder(context)
                    .setTitle(R.string.MoGramHistoryExcludedTitle)
                    .setMessage(labels[which])
                    .setPositiveButton(R.string.MoGramHistoryExcludedRemove) { _, _ ->
                        MoGramMessageHistoryStore.removeExclusion(dialogId)
                        listView.adapter?.update(true)
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
        builder.setPositiveButton(R.string.MoGramHistoryAddExclusion) { _, _ -> showDialogPicker() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showDialogPicker() {
        val args = Bundle().apply {
            putBoolean("onlySelect", true)
            putBoolean("checkCanWrite", false)
            putBoolean("allowGlobalSearch", false)
        }
        val picker = DialogsActivity(args)
        picker.setDelegate { fragment, dialogs, _, _, _, _, _, _ ->
            picker.finishFragment()
            dialogs?.forEach { selected -> MoGramMessageHistoryStore.addExclusion(selected.dialogId) }
            listView.adapter?.update(true)
            true
        }
        presentFragment(picker)
    }

    private fun showDeletedHistory() {
        val rows = MoGramDeletedMessageHistory.entries().map { entry ->
            val name = dialogName(entry.dialogId)
            "$name  ·  #${entry.messageId}\n${formatTime(entry.deletedAt)}\n${entry.text.ifBlank { "[مرفق]" }}"
        }
        showHistory(R.string.MoGramHistoryViewDeleted, rows)
    }

    private fun showEditedHistory() {
        val rows = MoGramMessageHistoryStore.editedEntries().map { entry ->
            "${dialogName(entry.dialogId)}  ·  #${entry.messageId}\n${formatTime(entry.eventAt)}\n${entry.text.ifBlank { "[مرفق]" }}"
        }
        showHistory(R.string.MoGramHistoryViewEdited, rows)
    }

    private fun showReadHistory() {
        val rows = MoGramMessageHistoryStore.readEntries().map { entry ->
            "${dialogName(entry.dialogId)}  ·  ${entry.direction}\n${formatTime(entry.observedAt)}\nmax_id=${entry.maxId}, unread=${entry.unreadCount}"
        }
        showHistory(R.string.MoGramHistoryViewRead, rows)
    }

    private fun showLastSeenHistory() {
        val rows = MoGramMessageHistoryStore.lastSeenEntries().map { entry ->
            "${dialogName(entry.userId)}\n${formatTime(entry.observedAt)}\n${entry.status} · expires=${entry.expires}"
        }
        showHistory(R.string.MoGramHistoryViewLastSeen, rows)
    }

    private fun dialogName(dialogId: Long): String = DialogObject.getName(UserConfig.selectedAccount, dialogId).ifBlank {
        LocaleController.formatString(R.string.MoGramHistoryUnknownDialog, if (dialogId < 0) -dialogId else dialogId)
    }

    private fun formatTime(timestamp: Long): String = DateFormat.getDateTimeInstance().format(Date(timestamp))

    private fun showHistory(titleRes: Int, rows: List<String>) {
        val message = rows.take(100).joinToString("\n\n").ifBlank { getString(R.string.MoGramHistoryNoRecords) }
        AlertDialog.Builder(context)
            .setTitle(titleRes)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
