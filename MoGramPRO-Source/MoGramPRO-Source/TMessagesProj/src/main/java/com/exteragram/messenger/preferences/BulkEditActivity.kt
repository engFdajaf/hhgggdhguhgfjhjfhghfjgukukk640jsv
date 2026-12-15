/*
 * Copyright @exteraGram, 2022-2026
 * Licensed under the GNU GPL v. 3 or later, with the additional terms
 * in ADDITIONAL_TERMS.md at the root of the repository.
 */
package com.exteragram.messenger.preferences

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.view.View
import android.widget.EditText
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.UserObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.tl.TL_account
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayList

/** Bulk editor applies an explicitly selected set of active accounts, reporting each account separately. */
class BulkEditActivity : BasePreferencesActivity() {
    private enum class Item { ACCOUNTS, FIRST_NAME, LAST_NAME, BIO, PHOTO, APPLY, PROTECT, CLEANUP }

    companion object { private const val PICK_PHOTO = 9471 }

    @JvmField val selectedAccountIds: MutableSet<Int> = activeAccounts().toMutableSet()
    private var firstName: String? = null
    private var lastName: String? = null
    private var biography: String? = null
    private var photoFile: File? = null
    private val status = linkedMapOf<Int, String>()
    private var generalStatus = ""

    override fun getTitle(): String = LocaleController.getString("SgramBulkEditTitle", R.string.Edit)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val active = activeAccounts()
        items.add(uButton(Item.ACCOUNTS, getString(R.string.SgramBulkSelectAccounts), R.drawable.msg_discussion,
            value = "${selectedAccountIds.intersect(active.toSet()).size}/${active.size}"))
        items.add(uButton(Item.FIRST_NAME, LocaleController.getString("SgramBulkFirstName", R.string.FirstName), value = firstName ?: getString(R.string.SgramBulkUnchanged)))
        items.add(uButton(Item.LAST_NAME, LocaleController.getString("SgramBulkLastName", R.string.LastName), value = lastName ?: getString(R.string.SgramBulkUnchanged)))
        items.add(uButton(Item.BIO, LocaleController.getString("SgramBulkBio", R.string.BioLimitTitle), value = biography ?: getString(R.string.SgramBulkUnchanged)))
        items.add(uButton(Item.PHOTO, LocaleController.getString("SgramBulkChoosePhoto", R.string.ChoosePhoto), R.drawable.msg_camera,
            value = if (photoFile == null) getString(R.string.None) else getString(R.string.SgramBulkPhotoSelected)))
        items.add(uButton(Item.APPLY, LocaleController.getString("SgramBulkApply", R.string.Done), R.drawable.msg_edit))
        items.add(uButton(Item.PROTECT, getString(R.string.SgramBulkEnableProtection), R.drawable.msg_block))
        items.add(uButton(Item.CLEANUP, getString(R.string.SgramBulkCleanupAccounts), R.drawable.msg_clearcache))
        val report = buildString {
            if (generalStatus.isNotEmpty()) append(generalStatus).append('\n')
            status.forEach { (account, message) -> append(LocaleController.formatString(R.string.SgramBulkAccountNumber, account + 1)).append(": ").append(message).append('\n') }
        }.ifBlank { getString(R.string.SgramBulkIntro) }
        items.add(UItem.asShadow(report))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (Item.entries.getOrNull(item.id - 1)) {
            Item.ACCOUNTS -> chooseAccounts()
            Item.FIRST_NAME -> editField("SgramBulkFirstName", R.string.FirstName, firstName) { firstName = it }
            Item.LAST_NAME -> editField("SgramBulkLastName", R.string.LastName, lastName) { lastName = it }
            Item.BIO -> editField("SgramBulkBio", R.string.BioLimitTitle, biography) { biography = it }
            Item.PHOTO -> pickPhoto()
            Item.APPLY -> applyProfileChanges()
            Item.PROTECT -> enableProtectionForSelected()
            Item.CLEANUP -> scanAndConfirmCleanup()
            null -> Unit
        }
    }

    private fun activeAccounts(): List<Int> = (0 until UserConfig.MAX_ACCOUNT_COUNT).filter {
        UserConfig.getInstance(it).isClientActivated
    }

    private fun selectedActiveAccounts(): List<Int> = selectedAccountIds.intersect(activeAccounts().toSet()).sorted()

    private fun editField(key: String, fallback: Int, oldValue: String?, save: (String) -> Unit) {
        val input = EditText(context).apply { setText(oldValue.orEmpty()); hint = LocaleController.getString(key, fallback) }
        AlertDialog.Builder(context).setTitle(LocaleController.getString(key, fallback)).setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> save(input.text.toString()); listView.adapter.update(true) }
            .show()
    }

    private fun chooseAccounts() {
        val accounts = activeAccounts()
        val labels = accounts.map { slot ->
            val user = MessagesController.getInstance(slot).getUser(UserConfig.getInstance(slot).clientUserId)
            "${slot + 1}: ${if (user == null) getString(R.string.Unknown) else UserObject.getUserName(user)}"
        }.toTypedArray()
        val checked = BooleanArray(accounts.size) { accounts[it] in selectedAccountIds }
        AlertDialog.Builder(context).setTitle(getString(R.string.SgramBulkSelectAccounts))
            .setMultiChoiceItems(labels, checked) { _, which, enabled ->
                if (enabled) selectedAccountIds.add(accounts[which]) else selectedAccountIds.remove(accounts[which])
            }
            .setPositiveButton(android.R.string.ok) { _, _ -> listView.adapter.update(true) }
            .show()
    }

    private fun pickPhoto() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, PICK_PHOTO)
    }

    override fun onActivityResultFragment(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResultFragment(requestCode, resultCode, data)
        if (requestCode != PICK_PHOTO || resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val destination = File(context.cacheDir, "sgram_bulk_profile_${System.currentTimeMillis()}.jpg")
            val input = context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("Selected image could not be opened")
            input.use { source -> FileOutputStream(destination).use { output -> source.copyTo(output) } }
            photoFile?.delete()
            photoFile = destination
            listView.adapter.update(true)
        } catch (e: Exception) {
            showMessage(LocaleController.formatString(R.string.SgramBulkPhotoFailed, e.message ?: ""))
        }
    }

    private fun applyProfileChanges() {
        val targets = selectedActiveAccounts()
        if (targets.isEmpty()) { showMessage(getString(R.string.SgramBulkNoAccounts)); return }
        if (firstName == null && lastName == null && biography == null && photoFile == null) {
            showMessage(getString(R.string.SgramBulkNoChanges)); return
        }
        status.clear()
        generalStatus = getString(R.string.SgramBulkApplying)
        listView.adapter.update(true)
        var waiting = targets.size
        fun accountFinished(account: Int, message: String) {
            status[account] = message
            waiting--
            if (waiting == 0) {
                generalStatus = getString(R.string.SgramBulkFinished)
                listView.adapter.update(true)
                photoFile?.delete()
                photoFile = null
            }
        }
        targets.forEach { account ->
            val controller = MessagesController.getInstance(account)
            val me = controller.getUser(UserConfig.getInstance(account).clientUserId)
            if (me == null) {
                accountFinished(account, getString(R.string.SgramBulkProfileUnavailable)); return@forEach
            }
            val needProfile = firstName != null || lastName != null || biography != null
            var pending = (if (needProfile) 1 else 0) + (if (photoFile != null) 1 else 0)
            var failed = false
            val reasons = mutableListOf<String>()
            fun operationFinished(error: String?) {
                if (error != null) { failed = true; reasons.add(error) }
                pending--
                if (pending == 0) accountFinished(account, if (failed) LocaleController.formatString(R.string.SgramBulkFailedDetails, reasons.joinToString("; ")) else getString(R.string.SgramBulkSuccess))
            }
            if (needProfile) {
                val req = TL_account.updateProfile()
                if (firstName != null || lastName != null) {
                    req.flags = req.flags or 1 or 2
                    req.first_name = firstName ?: me.first_name
                    req.last_name = lastName ?: me.last_name
                }
                if (biography != null) { req.flags = req.flags or 4; req.about = biography!! }
                ConnectionsManager.getInstance(account).sendRequest(req) { response, error ->
                    AndroidUtilities.runOnUIThread {
                        if (error != null || response !is TLRPC.User) operationFinished(error?.text ?: "Unexpected profile response")
                        else { controller.putUser(response, true); operationFinished(null) }
                    }
                }
            }
            val sourcePhoto = photoFile
            if (sourcePhoto != null) {
                val accountPhoto = File(context.cacheDir, "sgram_bulk_${account}_${System.nanoTime()}.jpg")
                try {
                    sourcePhoto.copyTo(accountPhoto, overwrite = true)
                    FileLoader.getInstance(account).uploadFile(accountPhoto.absolutePath) { uploaded ->
                        AndroidUtilities.runOnUIThread {
                            if (uploaded == null) {
                                accountPhoto.delete()
                                operationFinished("Photo upload failed")
                            } else {
                                val request = TLRPC.TL_photos_uploadProfilePhoto().apply { file = uploaded; flags = flags or 1 }
                                ConnectionsManager.getInstance(account).sendRequest(request) { _, error ->
                                    AndroidUtilities.runOnUIThread {
                                        accountPhoto.delete()
                                        operationFinished(error?.text)
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    accountPhoto.delete()
                    operationFinished(e.message ?: "Photo could not be read")
                }
            }
            if (pending == 0) accountFinished(account, getString(R.string.SgramBulkSuccess))
        }
    }

    private fun enableProtectionForSelected() {
        val targets = selectedActiveAccounts()
        if (targets.isEmpty()) { showMessage(getString(R.string.SgramBulkNoAccounts)); return }
        status.clear()
        generalStatus = getString(R.string.SgramBulkProtectionApplying)
        listView.adapter.update(true)
        var waiting = targets.size
        targets.forEach { account ->
            SessionProtectionController.enable(account) { success ->
                status[account] = if (success) getString(R.string.SgramBulkProtectionEnabled) else getString(R.string.SgramBulkProtectionFailed)
                waiting--
                if (waiting == 0) {
                    generalStatus = getString(R.string.SgramBulkFinished)
                    listView.adapter.update(true)
                }
            }
        }
    }

    private fun scanAndConfirmCleanup() {
        val targets = selectedActiveAccounts()
        if (targets.isEmpty()) { showMessage(getString(R.string.SgramBulkNoAccounts)); return }
        generalStatus = getString(R.string.SgramBulkCleanupScanning)
        status.clear()
        listView.adapter.update(true)
        val previews = linkedMapOf<Int, AccountCleanupController.Preview>()
        val errors = linkedMapOf<Int, String>()
        var waiting = targets.size
        targets.forEach { account ->
            AccountCleanupController.scan(account) { preview, error ->
                if (error != null || !preview.complete) errors[account] = error ?: getString(R.string.SgramCleanupIncomplete)
                else previews[account] = preview
                waiting--
                if (waiting == 0) {
                    if (errors.isNotEmpty()) {
                        generalStatus = getString(R.string.SgramBulkCleanupScanFailed)
                        status.putAll(errors)
                        listView.adapter.update(true)
                        return@scan
                    }
                    val details = buildString {
                        append(getString(R.string.SgramBulkCleanupPreviewIntro)).append("\n\n")
                        previews.forEach { (slot, p) ->
                            append(LocaleController.formatString(R.string.SgramBulkAccountNumber, slot + 1)).append(": ")
                            append(LocaleController.formatString(R.string.SgramCleanupSummaryCounts, p.groups.size, p.bots.size, p.privateUsers.size)).append('\n')
                            p.all().forEach { append("• ").append(it.displayName).append('\n') }
                            append('\n')
                        }
                        append(getString(R.string.SgramCleanupEffectNotice))
                    }
                    AlertDialog.Builder(context).setTitle(getString(R.string.SgramBulkCleanupPreviewTitle)).setMessage(details)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(getString(R.string.SgramCleanupReviewConfirm)) { _, _ -> confirmBulkCleanup(previews) }
                        .show()
                }
            }
        }
    }

    private fun confirmBulkCleanup(previews: Map<Int, AccountCleanupController.Preview>) {
        AlertDialog.Builder(context).setTitle(getString(R.string.SgramCleanupFinalTitle))
            .setMessage(LocaleController.formatString(R.string.SgramBulkCleanupFinalBody, previews.size))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(getString(R.string.SgramCleanupContinue)) { _, _ ->
                generalStatus = getString(R.string.SgramBulkCleanupWorking)
                status.clear()
                listView.adapter.update(true)
                var waiting = previews.size
                previews.forEach { (account, preview) ->
                    AccountCleanupController.execute(account, preview) { execution ->
                        val succeeded = execution.results.count { it.success }
                        val failed = execution.results.count { it.confirmed && !it.success }
                        val unconfirmed = execution.results.count { !it.confirmed }
                        status[account] = LocaleController.formatString(R.string.SgramBulkCleanupResult, succeeded, failed, unconfirmed)
                        waiting--
                        if (waiting == 0) {
                            generalStatus = getString(R.string.SgramBulkFinished)
                            listView.adapter.update(true)
                        }
                    }
                }
            }.show()
    }

    private fun showMessage(message: String) {
        AlertDialog.Builder(context).setMessage(message).setPositiveButton(android.R.string.ok, null).show()
    }
}
