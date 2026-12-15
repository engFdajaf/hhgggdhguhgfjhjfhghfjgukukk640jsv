/*
 * Copyright @exteraGram, 2022-2026
 * Licensed under the GNU GPL v. 3 or later, with the additional terms
 * in ADDITIONAL_TERMS.md at the root of the repository.
 */
package com.exteragram.messenger.preferences

import android.view.View
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.ArrayList

/** Settings screen for protection against sessions not trusted at enable time. */
class ProtectionModeActivity : BasePreferencesActivity() {
    private enum class Item { ENABLE }

    override fun getTitle(): String = getString(R.string.ProtectionMode)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(uCheck(Item.ENABLE, getString(R.string.ProtectionMode), SessionProtectionController.isEnabled(currentAccount), linkAlias = "sessionProtection"))
        items.add(UItem.asShadow(getString(R.string.SgramProtectionDescription)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id != Item.ENABLE.ordinal + 1) return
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
}
