/*
 * Copyright @exteraGram, 2022-2026
 * Licensed under the GNU GPL v. 3 or later, with the additional terms
 * in ADDITIONAL_TERMS.md at the root of the repository.
 */
package com.exteragram.messenger.preferences

import android.view.View
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import com.exteragram.messenger.utils.MoGramSecurityLog
import java.util.ArrayList

/** Settings screen for protection against sessions not trusted at enable time. */
class ProtectionModeActivity : BasePreferencesActivity() {
    private enum class Item { ENABLE, OPEN_LOG, END_OTHER }

    override fun getTitle(): String = getString(R.string.ProtectionMode)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(uCheck(Item.ENABLE, getString(R.string.ProtectionMode), SessionProtectionController.isEnabled(currentAccount), linkAlias = "sessionProtection"))
        items.add(UItem.asShadow(getString(R.string.SgramProtectionDescription)))
        items.add(uButton(Item.OPEN_LOG, getString(R.string.MoGramSecurityLogTitle)))
        items.add(uButton(Item.END_OTHER, getString(R.string.MoGramSecurityEndOtherSessions)))
        items.add(UItem.asShadow(getString(R.string.MoGramSecurityLogHint)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            Item.ENABLE.ordinal + 1 -> {
                val currentlyEnabled = SessionProtectionController.isEnabled(currentAccount)
                if (currentlyEnabled) {
                    SessionProtectionController.disable(currentAccount)
                    listView.adapter.update(true)
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.chats_infotip, getString(R.string.SgramProtectionDisabled)).show()
                } else {
                    item.setChecked(false)
                    SessionProtectionController.enable(currentAccount) { success ->
                        if (success) {
                            if (fragmentView != null) listView.adapter.update(true)
                            BulletinFactory.of(this).createSimpleBulletin(R.raw.chats_infotip, getString(R.string.SgramProtectionEnabled)).show()
                            SessionProtectionController.auditActiveSessions(currentAccount)
                        } else {
                            if (fragmentView != null) listView.adapter.update(true)
                            BulletinFactory.of(this).createSimpleBulletin(R.raw.chats_infotip, getString(R.string.SgramProtectionEnableFailed)).show()
                        }
                    }
                }
            }
            Item.OPEN_LOG.ordinal + 1 -> {
                presentFragment(MoGramSecurityLogActivity())
            }
            Item.END_OTHER.ordinal + 1 -> {
                confirmEndOtherSessions()
            }
        }
    }

    private fun confirmEndOtherSessions() {
        val activity = parentActivity ?: return
        val builder = AlertDialog.Builder(activity)
        builder.setTitle(getString(R.string.MoGramSecurityEndOtherSessions))
        builder.setMessage(getString(R.string.MoGramSecurityEndOtherConfirm))
        builder.setPositiveButton(getString(R.string.MoGramSecurityEndOtherSessions)) { _, _ ->
            SessionProtectionController.terminateAllOtherSessions(currentAccount) { killed ->
                AndroidUtilities.runOnUIThread {
                    if (fragmentView != null) {
                        BulletinFactory.of(this).createSimpleBulletin(
                            R.raw.chats_infotip,
                            getString(R.string.MoGramSecurityEndOtherDone) + " (" + killed + ")"
                        ).show()
                    }
                }
            }
        }
        builder.setNegativeButton(getString(R.string.Cancel), null)
        builder.show()
    }
}
