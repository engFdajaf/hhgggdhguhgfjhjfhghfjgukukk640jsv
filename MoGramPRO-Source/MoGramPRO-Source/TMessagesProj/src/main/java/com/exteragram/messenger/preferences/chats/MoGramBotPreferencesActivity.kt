package com.exteragram.messenger.preferences.chats

import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import com.exteragram.messenger.preferences.BasePreferencesActivity
import com.exteragram.messenger.utils.MoGramBotTools
import com.exteragram.messenger.utils.MoGramChatsPrivacy
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.ArrayList

/**
 * MoGram PRO "Bot Tools" page — visible ONLY for accounts logged in as bots.
 */
class MoGramBotPreferencesActivity : BasePreferencesActivity() {
    private enum class Setting {
        STARS,
        FREEZE_BOT,
        EDIT_NAME,
        EDIT_ABOUT,
        EDIT_DESC,
        KILL_BOT,
        KILL_REPLY,
        PURGE_MEMBERS
    }

    private var currentAbout: String? = null
    private var currentDesc: String? = null
    private var infoLoaded = false

    private val account: Int get() = UserConfig.selectedAccount

    override fun getTitle(): String = getString(R.string.MoGramBotToolsTitle)

    override fun onFragmentCreate(): Boolean {
        loadInfo()
        return super.onFragmentCreate()
    }

    private fun loadInfo() {
        MoGramBotTools.loadBotInfo(account) { about, description ->
            currentAbout = about ?: ""
            currentDesc = description ?: ""
            infoLoaded = true
            if (fragmentView != null) listView.adapter?.update(true)
        }
    }

    private fun displayValue(v: String?): String {
        if (!infoLoaded) return getString(R.string.MoGramBotLoadingValue)
        if (v.isNullOrEmpty()) return getString(R.string.MoGramBotEmptyValue)
        val line = v.lines().firstOrNull() ?: ""
        return if (line.length > 24) line.substring(0, 24) + "…" else line
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val selfId = UserConfig.getInstance(account).getClientUserId()
        val botStars = org.telegram.ui.Stars.BotStarsController.getInstance(account)
        botStars.preloadStarsStats(selfId)
        val botBalance = botStars.getAvailableBalance(selfId)
        items.add(uButton(Setting.STARS, getString(R.string.MoGramBotStarsTitle),
            icon = R.drawable.settings_stars,
            value = if (botBalance > 0) org.telegram.ui.Stars.StarsIntroActivity.formatStarsAmountString(
                org.telegram.tgnet.tl.TL_stars.StarsAmount.ofStars(botBalance), 0.85f, ' ') else null,
            subtext = getString(R.string.MoGramBotStarsSub)))
        items.add(UItem.asHeader(getString(R.string.MoGramBotToolsIdentity)))
        items.add(uButton(Setting.FREEZE_BOT, getString(R.string.MoGramBotFreeze)))
        items.add(uButton(Setting.EDIT_NAME, getString(R.string.MoGramBotEditName),
            value = displayValue(UserConfig.getInstance(account).getCurrentUser()?.first_name)))
        items.add(uButton(Setting.EDIT_ABOUT, getString(R.string.MoGramBotEditAbout),
            value = displayValue(currentAbout)))
        items.add(uButton(Setting.EDIT_DESC, getString(R.string.MoGramBotEditDesc),
            value = displayValue(currentDesc)))
        items.add(UItem.asShadow(getString(R.string.MoGramBotIdentityInfo)))
        items.add(UItem.asHeader(getString(R.string.MoGramBotToolsKilling)))
        items.add(uCheck(Setting.KILL_BOT, getString(R.string.MoGramBotKillBot), MoGramBotTools.isKillBotEnabled(account)))
        items.add(uButton(Setting.KILL_REPLY, getString(R.string.MoGramBotKillReply), value = MoGramBotTools.getKillBotReply(account)))
        items.add(UItem.asHeader(getString(R.string.MoGramBotToolsMembers)))
        items.add(uButton(Setting.PURGE_MEMBERS, getString(R.string.MoGramBotPurgeMembers)))
        items.add(UItem.asShadow(getString(R.string.MoGramBotToolsInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id !in 1..Setting.entries.size) return
        when (Setting.entries[item.id - 1]) {
            Setting.STARS -> presentFragment(
                org.telegram.ui.Stars.BotStarsActivity(
                    org.telegram.ui.Stars.BotStarsActivity.TYPE_STARS,
                    UserConfig.getInstance(account).getClientUserId()
                )
            )
            Setting.FREEZE_BOT -> {
                val builder = AlertDialog.Builder(parentActivity ?: return)
                if (MoGramBotTools.isFrozen(account)) {
                    builder.setTitle(getString(R.string.MoGramBotFreeze))
                    builder.setMessage(getString(R.string.MoGramBotUnfreezeConfirm))
                    builder.setPositiveButton(getString(R.string.MoGramBotUnfreeze)) { _, _ ->
                        MoGramBotTools.unfreezeBot(account)
                        listView.adapter?.update(true)
                    }
                } else {
                    builder.setTitle(getString(R.string.MoGramBotFreeze))
                    builder.setMessage(getString(R.string.MoGramBotFreezeConfirm))
                    builder.setPositiveButton(getString(R.string.MoGramBotFreeze)) { _, _ ->
                        MoGramBotTools.freezeBot(account)
                        listView.adapter?.update(true)
                    }
                }
                builder.setNegativeButton(getString(R.string.Cancel), null)
                builder.show()
            }
            Setting.EDIT_NAME -> {
                showTextInput(getString(R.string.MoGramBotEditName), UserConfig.getInstance(account).getCurrentUser()?.first_name ?: "") { text ->
                    saveInfo(text, null, null)
                }
            }
            Setting.EDIT_ABOUT -> {
                showTextInput(getString(R.string.MoGramBotEditAbout), currentAbout ?: "") { text ->
                    saveInfo(null, text, null)
                }
            }
            Setting.EDIT_DESC -> {
                showTextInput(getString(R.string.MoGramBotEditDesc), currentDesc ?: "") { text ->
                    saveInfo(null, null, text)
                }
            }
            Setting.KILL_BOT -> {
                MoGramBotTools.setKillBot(account, !MoGramBotTools.isKillBotEnabled(account))
                listView.adapter?.update(true)
            }
            Setting.KILL_REPLY -> {
                showTextInput(getString(R.string.MoGramBotKillReply), MoGramBotTools.getKillBotReply(account)) { text ->
                    MoGramBotTools.setKillBotReply(account, text)
                    listView.adapter?.update(true)
                }
            }
            Setting.PURGE_MEMBERS -> showPurgeDialog()
        }
    }

    private fun saveInfo(name: String?, about: String?, description: String?) {
        MoGramBotTools.setBotInfo(account, name, about, description) { success, error ->
            if (success) {
                if (name != null) {
                    // first_name updated locally by MoGramBotTools
                }
                if (about != null) currentAbout = about
                if (description != null) currentDesc = description
                if (fragmentView != null) listView.adapter?.update(true)
                com.exteragram.messenger.utils.MoGramChatsPrivacy.showBulletin(this, getString(R.string.MoGramBotSaved))
            } else {
                com.exteragram.messenger.utils.MoGramChatsPrivacy.showBulletin(
                    this, getString(R.string.MoGramBotSaveFailed) + (error?.let { ": " + it } ?: ""))
            }
        }
    }

    private fun showTextInput(title: String, initial: String, onDone: (String) -> Unit) {
        val activity = parentActivity ?: return
        val editText = EditTextBoldCursor(activity)
        editText.setTextSize(18f)
        editText.setText(initial)
        editText.setSelection(initial.length)
        val container = FrameLayout(activity)
        val pad = AndroidUtilities.dp(24f)
        container.setPadding(pad, AndroidUtilities.dp(12f), pad, 0)
        container.addView(
            editText,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        )
        val builder = AlertDialog.Builder(activity)
        builder.setTitle(title)
        builder.setView(container)
        builder.setPositiveButton(getString(R.string.Done)) { _, _ -> onDone(editText.text.toString()) }
        builder.setNegativeButton(getString(R.string.Cancel), null)
        builder.show()
    }

    private fun showPurgeDialog() {
        val activity = parentActivity ?: return
        val controller = org.telegram.messenger.MessagesController.getInstance(account)
        val candidates = ArrayList<org.telegram.tgnet.TLRPC.Chat>()
        val seen = HashSet<Long>()
        val dialogs = controller.getAllDialogs()
        for (dialog in dialogs) {
            if (dialog.id >= 0) continue
            val chat = controller.getChat(-dialog.id) ?: continue
            if (chat.broadcast || chat.megagroup) {
                if (chat.creator || chat.admin_rights != null || chat.banned_rights == null) {
                    if (seen.add(chat.id)) candidates.add(chat)
                }
            }
        }
        if (candidates.isEmpty()) {
            MoGramChatsPrivacy.showBulletin(this, getString(R.string.MoGramBotNoAdminChats))
            return
        }
        val names = candidates.map { it.title }.toTypedArray()
        val builder = AlertDialog.Builder(activity)
        builder.setTitle(getString(R.string.MoGramBotPurgePick))
        builder.setItems(names) { _, which ->
            val chat = candidates[which]
            val confirm = AlertDialog.Builder(activity)
            confirm.setTitle(getString(R.string.MoGramBotPurgeMembers))
            confirm.setMessage(getString(R.string.MoGramBotPurgeConfirm))
            confirm.setPositiveButton(getString(R.string.MoGramBotPurgeMembers)) { _, _ ->
                org.telegram.messenger.AndroidUtilities.runOnUIThread {
                    MoGramBotTools.purgeMembers(account, -chat.id) { kicked, skipped, error ->
                        val msg = if (error != null) {
                            getString(R.string.MoGramBotPurgeFailed) + ": " + error
                        } else {
                            getString(R.string.MoGramBotPurgeDone) + " (" + kicked + ")"
                        }
                        try {
                            com.exteragram.messenger.utils.MoGramChatsPrivacy.showBulletin(this@MoGramBotPreferencesActivity, msg)
                        } catch (t: Throwable) {
                        }
                    }
                }
            }
            confirm.setNegativeButton(getString(R.string.Cancel), null)
            confirm.show()
        }
        builder.setNegativeButton(getString(R.string.Cancel), null)
        builder.show()
    }
}
