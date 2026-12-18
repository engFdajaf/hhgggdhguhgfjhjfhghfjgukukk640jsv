/*
 * Local session export page. Session data is a bearer credential.
 * Licensed with the rest of this application under its project terms.
 */
package com.exteragram.messenger.preferences

import android.app.AlertDialog
import android.view.View
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.BuildVars
import org.telegram.messenger.ContactsController
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.ArrayList

/**
 * Dedicated session-export page: one format, any number of signed-in accounts,
 * a single batched export into Downloads/MoGram PRO and a per-account report.
 */
class MoGramSessionExportActivity : BasePreferencesActivity() {

    private enum class Item { EXPORT }

    private class AccountRow(val accountNum: Int, val name: String, val detail: String)

    private var selectedFormat: SessionExportFormat = SessionExportFormat.TELETHON_SQLITE
    private val selectedAccounts = LinkedHashSet<Int>()
    private var exporting = false
    private var reportLines: MutableList<String> = ArrayList()

    override fun getTitle(): String = getString(R.string.SgramSessionExport)

    private val supportedFormats: List<SessionExportFormat> =
        SessionExportFormat.entries.filter { it.supported }

    private fun collectAccounts(): List<AccountRow> {
        val rows = ArrayList<AccountRow>()
        for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            val userConfig = AccountInstance.getInstance(a).userConfig
            if (!userConfig.isClientActivated) continue
            val user = userConfig.getCurrentUser() ?: continue
            val name = ContactsController.formatName(user).ifBlank { "ID " + user.id }
            val detail = when {
                user.bot -> getString(R.string.SgramSessionExportAccountBot)
                !user.phone.isNullOrEmpty() -> "+" + user.phone
                else -> "ID " + user.id
            }
            rows.add(AccountRow(a, name, detail))
        }
        return rows
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asShadow(getString(R.string.SgramSessionExportIntro)))

        items.add(UItem.asHeader(getString(R.string.SgramSessionExportFormatHeader)))
        for (format in supportedFormats) {
            val value = if (format.sqliteType != 0) {
                getString(R.string.SgramSessionExportValueSqlite)
            } else {
                getString(R.string.SgramSessionExportValueString)
            }
            val item = UItem.asRadio(ITEM_FORMAT_BASE + format.ordinal, format.label, value)
            item.checked = format == selectedFormat
            items.add(item)
        }
        items.add(UItem.asShadow(getString(R.string.SgramSessionExportUnsupportedNote)))

        val accounts = collectAccounts()
        selectedAccounts.retainAll(accounts.map { it.accountNum }.toSet())
        items.add(UItem.asHeader(getString(R.string.SgramSessionExportAccountsHeader)))
        for (account in accounts) {
            val item = uCheck(
                ITEM_ACCOUNT_BASE + account.accountNum,
                account.name,
                selectedAccounts.contains(account.accountNum),
                subtext = account.detail,
            )
            items.add(item)
        }
        if (accounts.size > 1) {
            val allSelected = accounts.isNotEmpty() && selectedAccounts.containsAll(accounts.map { it.accountNum })
            items.add(uCheck(ITEM_SELECT_ALL, getString(R.string.SgramSessionExportSelectAll), allSelected))
        }
        items.add(UItem.asShadow(getString(R.string.SgramSessionExportAccountsNote)))
        items.add(UItem.asShadow(getString(R.string.SgramSessionExportWarning)))

        val count = selectedAccounts.size
        items.add(
            uButton(
                Item.EXPORT,
                getString(R.string.SgramSessionExportBtn),
                R.drawable.msg_download,
                value = if (count > 0) Integer.toString(count) else null,
                accent = true,
            )
        )
        if (exporting) {
            items.add(UItem.asShadow(getString(R.string.SgramSessionExportWorking)))
        }
        if (reportLines.isNotEmpty()) {
            items.add(UItem.asShadow(
                getString(R.string.SgramSessionExportResultsHeader) + "\n" + reportLines.joinToString("\n")
            ))
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == Item.EXPORT.ordinal + 1 -> confirmAndExport()
            item.id in ITEM_FORMAT_BASE until ITEM_FORMAT_BASE + SessionExportFormat.entries.size -> {
                val format = SessionExportFormat.entries[item.id - ITEM_FORMAT_BASE]
                if (format.supported && !exporting && format != selectedFormat) {
                    selectedFormat = format
                    listView.adapter.update(true)
                } else if (!format.supported) {
                    showUnsupported(format)
                }
            }
            item.id == ITEM_SELECT_ALL -> {
                if (exporting) return
                val accounts = collectAccounts()
                if (selectedAccounts.containsAll(accounts.map { it.accountNum })) {
                    selectedAccounts.clear()
                } else {
                    accounts.forEach { selectedAccounts.add(it.accountNum) }
                }
                listView.adapter.update(true)
            }
            item.id >= ITEM_ACCOUNT_BASE -> {
                if (exporting) return
                val accountNum = item.id - ITEM_ACCOUNT_BASE
                if (!selectedAccounts.remove(accountNum)) selectedAccounts.add(accountNum)
                listView.adapter.update(true)
            }
        }
    }

    private fun showUnsupported(format: SessionExportFormat) {
        AlertDialog.Builder(context)
            .setTitle(getString(R.string.SgramSessionExportUnsupportedTitle))
            .setMessage(getString(format.unsupportedMessageRes))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun confirmAndExport() {
        if (exporting) return
        if (selectedAccounts.isEmpty()) {
            AndroidUtilities.runOnUIThread {
                AlertDialog.Builder(context)
                    .setTitle(getTitle())
                    .setMessage(getString(R.string.SgramSessionExportNoSelection))
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
            return
        }
        val accounts = collectAccounts().filter { selectedAccounts.contains(it.accountNum) }
        val listing = accounts.joinToString("\n") { "• " + it.name }
        AlertDialog.Builder(context)
            .setTitle(getTitle())
            .setMessage(getString(R.string.SgramSessionExportWarning) + "\n\n" + listing)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(getString(R.string.SgramSessionExportConfirm)) { _, _ -> runExport(accounts) }
            .show()
    }

    private fun runExport(accounts: List<AccountRow>) {
        val appContext = context.applicationContext
        val format = selectedFormat
        exporting = true
        reportLines = ArrayList()
        listView.adapter.update(true)
        Thread({
            for (account in accounts) {
                var nativeData: ByteArray? = null
                var success = false
                var detail: String
                try {
                    val userConfig = UserConfig.getInstance(account.accountNum)
                    val userId = userConfig.getClientUserId()
                    if (userId <= 0 || ConnectionsManager.native_isTestBackend(account.accountNum) != 0) {
                        throw IllegalStateException(getString(R.string.SgramSessionExportUnavailable))
                    }
                    nativeData = ConnectionsManager.native_getSessionExportData(account.accountNum)
                        ?: throw IllegalStateException(getString(R.string.SgramSessionExportUnavailable))
                    val filename = SessionExportService.export(
                        appContext,
                        format,
                        nativeData,
                        userId,
                        userConfig.getCurrentUser()?.bot == true,
                        BuildVars.getExteraAppId()
                    )
                    nativeData = null
                    success = true
                    detail = filename
                } catch (error: Throwable) {
                    nativeData?.fill(0)
                    detail = error.localizedMessage ?: getString(R.string.SgramSessionExportUnavailable)
                }
                val line = (if (success) "✓ " else "✗ ") + account.name + " — " + detail
                AndroidUtilities.runOnUIThread {
                    reportLines.add(line)
                    listView.adapter.update(true)
                }
            }
            AndroidUtilities.runOnUIThread {
                exporting = false
                listView.adapter.update(true)
                AlertDialog.Builder(context)
                    .setTitle(getString(R.string.SgramSessionExportResultsHeader))
                    .setMessage(reportLines.joinToString("\n"))
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }, "mogram-session-export").start()
    }

    private companion object {
        const val ITEM_FORMAT_BASE = 100
        const val ITEM_SELECT_ALL = 500
        const val ITEM_ACCOUNT_BASE = 1000
    }
}
