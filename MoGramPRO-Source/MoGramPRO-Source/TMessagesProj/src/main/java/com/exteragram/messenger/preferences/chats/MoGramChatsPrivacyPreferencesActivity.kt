package com.exteragram.messenger.preferences.chats

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import com.exteragram.messenger.utils.MoGramChatsPrivacy
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.ArrayList

/**
 * MoGram PRO chats privacy settings: PIN, biometrics, notification content
 * hiding for locked chats and cleanup actions for hidden/locked chats.
 */
class MoGramChatsPrivacyPreferencesActivity : BasePreferencesActivity() {
    private enum class Setting {
        SET_PIN,
        BIOMETRIC,
        HIDE_LOCKED_NOTIFICATIONS,
        UNHIDE_ALL,
        UNLOCK_ALL
    }

    override fun getTitle(): String = getString(R.string.MoGramChatsPrivacyTitle)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val account = UserConfig.selectedAccount
        items.add(UItem.asHeader(getString(R.string.MoGramChatsPrivacyHeader)))
        items.add(
            uButton(
                Setting.SET_PIN,
                getString(R.string.MoGramChatsPrivacySetPin),
                value = if (MoGramChatsPrivacy.isPinSet(account)) getString(R.string.MoGramChatsPrivacyPinSet) else getString(R.string.MoGramChatsPrivacyPinNotSet)
            )
        )
        items.add(uCheck(Setting.BIOMETRIC, getString(R.string.MoGramChatsPrivacyBiometric), MoGramChatsPrivacy.biometricEnabled(account)))
        items.add(uCheck(Setting.HIDE_LOCKED_NOTIFICATIONS, getString(R.string.MoGramHideLockedNotificationContent), MoGramChatsPrivacy.hideLockedNotificationContent(account)))
        items.add(UItem.asShadow(getString(R.string.MoGramChatsPrivacySecretEntryInfo)))
        items.add(uButton(Setting.UNHIDE_ALL, getString(R.string.MoGramUnhideAllChats)))
        items.add(uButton(Setting.UNLOCK_ALL, getString(R.string.MoGramUnlockAllChats)))
        items.add(
            UItem.asShadow(
                getString(R.string.MoGramHiddenCount) + ": " + MoGramChatsPrivacy.hiddenDialogsCount(account) + "\n" +
                        getString(R.string.MoGramLockedCount) + ": " + MoGramChatsPrivacy.lockedDialogs(account).size
            )
        )
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id !in 1..Setting.entries.size) return
        val account = UserConfig.selectedAccount
        when (Setting.entries[item.id - 1]) {
            Setting.SET_PIN -> {
                MoGramChatsPrivacy.showPinSetupDialog(this) { listView.adapter?.update(true) }
            }
            Setting.BIOMETRIC -> {
                if (!MoGramChatsPrivacy.biometricEnabled(account) && !MoGramChatsPrivacy.isPinSet(account)) {
                    MoGramChatsPrivacy.showBulletin(this, getString(R.string.MoGramChatsPrivacyNeedPinFirst))
                    return
                }
                MoGramChatsPrivacy.setBiometricEnabled(account, !MoGramChatsPrivacy.biometricEnabled(account))
                listView.adapter?.update(true)
            }
            Setting.HIDE_LOCKED_NOTIFICATIONS -> {
                MoGramChatsPrivacy.setHideLockedNotificationContent(account, !MoGramChatsPrivacy.hideLockedNotificationContent(account))
                listView.adapter?.update(true)
            }
            Setting.UNHIDE_ALL -> {
                MoGramChatsPrivacy.hiddenDialogs(account).forEach { MoGramChatsPrivacy.setHidden(account, it, false) }
                MoGramChatsPrivacy.showBulletin(this, getString(R.string.MoGramChatUnhiddenToast))
                listView.adapter?.update(true)
            }
            Setting.UNLOCK_ALL -> {
                MoGramChatsPrivacy.lockedDialogs(account).forEach { MoGramChatsPrivacy.setLocked(account, it, false) }
                MoGramChatsPrivacy.showBulletin(this, getString(R.string.MoGramChatUnlockedToast))
                listView.adapter?.update(true)
            }
        }
    }
}
