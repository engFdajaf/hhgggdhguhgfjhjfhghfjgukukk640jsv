/*
 * Copyright @exteraGram, 2022-2026
 * Licensed under the GNU GPL v. 3 or later, with the additional terms
 * in ADDITIONAL_TERMS.md at the root of the repository.
 */
package com.exteragram.messenger.preferences

import android.app.AlertDialog
import android.view.View
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.ArrayList

/** Account-scoped cleanup screen; nothing is changed until a complete scan is reviewed and confirmed. */
class AccountCleanupActivity : BasePreferencesActivity() {
    private enum class Item { SCAN }
    private var status = ""
    private var preview: AccountCleanupController.Preview? = null

    override fun getTitle(): String = getString(R.string.AccountCleanup)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(uButton(Item.SCAN, getString(R.string.SgramCleanupScan), R.drawable.msg_search))
        items.add(UItem.asShadow(status.ifBlank { getString(R.string.SgramCleanupIntro) }))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == Item.SCAN.ordinal + 1) scanAndPreview()
    }

    private fun scanAndPreview() {
        preview = null
        status = getString(R.string.SgramCleanupScanning)
        listView.adapter.update(true)
        AccountCleanupController.scan(currentAccount) { result, error ->
            if (error != null || !result.complete) {
                status = getString(R.string.SgramCleanupIncomplete)
                listView.adapter.update(true)
                AlertDialog.Builder(context)
                    .setTitle(getString(R.string.SgramCleanupTitle))
                    .setMessage(status + "\n\n" + (error ?: getString(R.string.SgramCleanupIncomplete)))
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                return@scan
            }
            preview = result
            status = getString(R.string.SgramCleanupPreviewReady)
            listView.adapter.update(true)
            val details = renderPreview(result)
            AlertDialog.Builder(context)
                .setTitle(getString(R.string.SgramCleanupPreviewTitle))
                .setMessage(details)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(getString(R.string.SgramCleanupReviewConfirm)) { _, _ -> confirmExecution() }
                .show()
        }
    }

    private fun renderPreview(p: AccountCleanupController.Preview): String = buildString {
        append(getString(R.string.SgramCleanupNoChangesYet)).append("\n\n")
        append(LocaleController.formatString(R.string.SgramCleanupGroupsCount, p.groups.size)).append('\n')
        p.groups.forEach { append("• ").append(it.displayName).append('\n') }
        append('\n').append(LocaleController.formatString(R.string.SgramCleanupBotsCount, p.bots.size)).append('\n')
        p.bots.forEach { append("• ").append(it.displayName).append('\n') }
        append('\n').append(LocaleController.formatString(R.string.SgramCleanupPrivateCount, p.privateUsers.size)).append('\n')
        p.privateUsers.forEach { append("• ").append(it.displayName).append('\n') }
        append('\n').append(getString(R.string.SgramCleanupEffectNotice))
    }

    private fun confirmExecution() {
        val confirmedPreview = preview ?: return
        AlertDialog.Builder(context)
            .setTitle(getString(R.string.SgramCleanupFinalTitle))
            .setMessage(getString(R.string.SgramCleanupFinalBody))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(getString(R.string.SgramCleanupContinue)) { _, _ ->
                status = getString(R.string.SgramCleanupWorking)
                listView.adapter.update(true)
                AccountCleanupController.execute(currentAccount, confirmedPreview) { execution ->
                    status = buildString {
                        append(getString(R.string.SgramCleanupResultsTitle)).append('\n')
                        execution.results.forEach { result ->
                            append(if (result.success) "✓ " else "• ")
                            append(result.target.displayName ?: result.target.dialogId.toString())
                            append(" — ").append(result.detail).append('\n')
                        }
                    }
                    listView.adapter.update(true)
                    AlertDialog.Builder(context)
                        .setTitle(getString(R.string.SgramCleanupResultsTitle))
                        .setMessage(status)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                }
            }
            .show()
    }
}
