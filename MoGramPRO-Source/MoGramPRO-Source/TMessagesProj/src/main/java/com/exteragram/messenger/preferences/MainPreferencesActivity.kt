/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package com.exteragram.messenger.preferences

import android.app.AlertDialog
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import com.exteragram.messenger.plugins.PluginsController
import com.exteragram.messenger.plugins.ui.PluginsActivity
import com.exteragram.messenger.preferences.appearance.AppearancePreferencesActivity
import com.exteragram.messenger.preferences.chats.ChatsPreferencesActivity
import com.exteragram.messenger.preferences.chats.MoGramGhostModePreferencesActivity
import com.exteragram.messenger.preferences.chats.MoGramMessageHistoryPreferencesActivity
import com.exteragram.messenger.preferences.components.HeaderSettingsCell
import com.exteragram.messenger.useSystemIconShape
import com.exteragram.messenger.utils.addIf
import com.exteragram.messenger.utils.system.VibratorUtils
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.BuildVars
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.LaunchActivity
import java.util.ArrayList

class MainPreferencesActivity : BasePreferencesActivity() {

    enum class PreferenceItem {
        HEADER_CELL,
        GENERAL_CATEGORY,
        APPEARANCE_CATEGORY,
        CHATS_CATEGORY,
        PLUGINS_CATEGORY,
        OTHER_CATEGORY,
        PROTECTION_MODE,
        ACCOUNT_CLEANUP,
        BULK_EDIT,
        SESSION_EXPORT,
        DEVELOPER_API,
        GHOST_MODE,
        MESSAGE_HISTORY,
        CHATS_PRIVACY,
        BOT_TOOLS,
        AUTO_POST;

        val id: Int = ordinal + 1
    }

    private lateinit var headerSettingsCell: HeaderSettingsCell

    override fun getTitle(): String = getString(R.string.Preferences)
    override fun needHideTitle(): Boolean = true

    override fun createView(context: Context): View {
        headerSettingsCell = HeaderSettingsCell(context)
        fragmentView = super.createView(context)
        if (parentLayout?.isRightLayout == true) actionBar.setBackButtonImage(R.drawable.ic_ab_close)
        return fragmentView
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asCustomShadow(headerSettingsCell, 198).setId(PreferenceItem.HEADER_CELL.id))
        items.add(uButton(PreferenceItem.AUTO_POST, getString(R.string.MoGramAutoPostTitle), R.drawable.msg_repeat, subtext = getString(R.string.MoGramAutoPostEntryInfo), linkAlias = "moGramAutoPost"))
        val currentIsBot = UserConfig.getInstance(currentAccount).getCurrentUser()?.bot == true
        if (currentIsBot) {
            items.add(uButton(PreferenceItem.BOT_TOOLS, getString(R.string.MoGramBotToolsTitle), R.drawable.msg_bot, subtext = getString(R.string.MoGramBotToolsIntro), linkAlias = "moGramBotTools"))
        }

        items.add(UItem.asHeader(getString(R.string.Categories)))
        items.add(uButton(PreferenceItem.GENERAL_CATEGORY, getString(R.string.General), R.drawable.msg_media, linkAlias = "general"))
        items.add(uButton(PreferenceItem.APPEARANCE_CATEGORY, getString(R.string.Appearance), R.drawable.msg_theme, linkAlias = "appearance"))
        items.add(uButton(PreferenceItem.CHATS_CATEGORY, getString(R.string.SearchAllChatsShort), R.drawable.msg_discussion, linkAlias = "chats"))
        items.add(uButton(PreferenceItem.GHOST_MODE, getString(R.string.MoGramGhostModeTitle), R.drawable.msg_block, subtext = getString(R.string.MoGramGhostModeEntryInfo), linkAlias = "moGramGhostMode"))
        items.add(uButton(PreferenceItem.CHATS_PRIVACY, getString(R.string.MoGramChatsPrivacyTitle), R.drawable.msg_secret, subtext = getString(R.string.MoGramChatsPrivacyEntryInfo), linkAlias = "moGramChatsPrivacy"))
        items.add(uButton(PreferenceItem.MESSAGE_HISTORY, getString(R.string.MoGramHistoryTitle), R.drawable.msg_fave, linkAlias = "moGramMessageHistory"))
        items.addIf(PluginsController.isPluginEngineSupported(), uButton(PreferenceItem.PLUGINS_CATEGORY, getString(R.string.Plugins), R.drawable.msg_plugins, linkAlias = "plugins"))
        items.add(uButton(PreferenceItem.OTHER_CATEGORY, getString(R.string.LocalOther), R.drawable.msg_fave, linkAlias = "other"))
        items.add(uButton(PreferenceItem.PROTECTION_MODE, getString(R.string.ProtectionMode), R.drawable.msg_block, linkAlias = "protectionMode"))
        items.add(uButton(PreferenceItem.ACCOUNT_CLEANUP, getString(R.string.AccountCleanup), R.drawable.msg_clearcache, linkAlias = "accountCleanup"))
        items.add(uButton(PreferenceItem.BULK_EDIT, getString(R.string.BulkEdit), R.drawable.msg_edit, linkAlias = "bulkEdit"))
        items.add(uButton(PreferenceItem.SESSION_EXPORT, getString(R.string.SgramSessionExport), R.drawable.msg_download, linkAlias = "sessionExport"))
        items.add(uButton(PreferenceItem.DEVELOPER_API, getString(R.string.SgramDeveloperApi), R.drawable.msg_plugins, linkAlias = "developerApi"))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id <= 0 || item.id > PreferenceItem.entries.size) return
        when (PreferenceItem.entries[item.id - 1]) {
            PreferenceItem.HEADER_CELL -> if (!BuildVars.PM_BUILD) (parentActivity as? LaunchActivity)?.checkAppUpdate(true)
            PreferenceItem.GENERAL_CATEGORY -> presentFragment(GeneralPreferencesActivity())
            PreferenceItem.APPEARANCE_CATEGORY -> presentFragment(AppearancePreferencesActivity())
            PreferenceItem.CHATS_CATEGORY -> presentFragment(ChatsPreferencesActivity())
            PreferenceItem.PLUGINS_CATEGORY -> presentFragment(PluginsActivity())
            PreferenceItem.OTHER_CATEGORY -> presentFragment(OtherPreferencesActivity())
            PreferenceItem.PROTECTION_MODE -> presentFragment(ProtectionModeActivity())
            PreferenceItem.ACCOUNT_CLEANUP -> presentFragment(AccountCleanupActivity())
            PreferenceItem.BULK_EDIT -> presentFragment(BulkEditActivity())
            PreferenceItem.SESSION_EXPORT -> showSessionExportFormats()
            PreferenceItem.DEVELOPER_API -> presentFragment(DeveloperApiActivity())
            PreferenceItem.GHOST_MODE -> presentFragment(MoGramGhostModePreferencesActivity())
            PreferenceItem.CHATS_PRIVACY -> presentFragment(com.exteragram.messenger.preferences.chats.MoGramChatsPrivacyPreferencesActivity())
            PreferenceItem.BOT_TOOLS -> presentFragment(com.exteragram.messenger.preferences.chats.MoGramBotPreferencesActivity())
            PreferenceItem.AUTO_POST -> presentFragment(AutoPostActivity())
            PreferenceItem.MESSAGE_HISTORY -> presentFragment(MoGramMessageHistoryPreferencesActivity())
        }
    }

    private fun showSessionExportFormats() {
        val formats = SessionExportFormat.entries.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle(getString(R.string.SgramSessionExportChooseFormat))
            .setItems(formats.map { it.label }.toTypedArray()) { _, index ->
                val format = formats[index]
                if (!format.supported) {
                    AlertDialog.Builder(context)
                        .setTitle(getString(R.string.SgramSessionExportUnsupportedTitle))
                        .setMessage(getString(format.unsupportedMessageRes))
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                } else {
                    confirmSessionExport(format)
                }
            }
            .show()
    }

    private fun confirmSessionExport(format: SessionExportFormat) {
        AlertDialog.Builder(context)
            .setTitle(getString(R.string.SgramSessionExportTitle))
            .setMessage(getString(R.string.SgramSessionExportWarning))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(getString(R.string.SgramSessionExportConfirm)) { _, _ -> exportSession(format) }
            .show()
    }

    private fun exportSession(format: SessionExportFormat) {
        val activity = parentActivity ?: return
        val account = currentAccount
        val userConfig = UserConfig.getInstance(account)
        val userId = userConfig.getClientUserId()
        val isBot = userConfig.getCurrentUser()?.bot == true
        val appContext = context.applicationContext
        Thread({
            var nativeData: ByteArray? = null
            try {
                if (userId <= 0 || ConnectionsManager.native_isTestBackend(account) != 0) {
                    throw IllegalStateException(getString(R.string.SgramSessionExportUnavailable))
                }
                nativeData = ConnectionsManager.native_getSessionExportData(account)
                    ?: throw IllegalStateException(getString(R.string.SgramSessionExportUnavailable))
                val filename = SessionExportService.export(
                    appContext,
                    format,
                    nativeData,
                    userId,
                    isBot,
                    BuildVars.getExteraAppId()
                )
                nativeData = null // SessionExportService clears it after writing.
                AndroidUtilities.runOnUIThread {
                    if (!activity.isFinishing) {
                        AlertDialog.Builder(activity)
                            .setTitle(getString(R.string.SgramSessionExportTitle))
                            .setMessage(getString(R.string.SgramSessionExportSaved) + "\n\n" + filename)
                            .setPositiveButton(android.R.string.ok, null)
                            .show()
                    }
                }
            } catch (error: Throwable) {
                nativeData?.fill(0)
                val detail = error.localizedMessage ?: getString(R.string.SgramSessionExportUnavailable)
                AndroidUtilities.runOnUIThread {
                    if (!activity.isFinishing) {
                        AlertDialog.Builder(activity)
                            .setTitle(getString(R.string.SgramSessionExportTitle))
                            .setMessage(LocaleController.formatString(R.string.SgramSessionExportError, detail))
                            .setPositiveButton(android.R.string.ok, null)
                            .show()
                    }
                }
            }
        }, "mogram-session-export").start()
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        if (item.id <= 0 || item.id > PreferenceItem.entries.size) return false
        if (PreferenceItem.entries[item.id - 1] == PreferenceItem.HEADER_CELL) {
            useSystemIconShape = !useSystemIconShape
            view.performHapticFeedback(VibratorUtils.getType(HapticFeedbackConstants.KEYBOARD_TAP), HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
            view.invalidate()
            return true
        }
        return super.onLongClick(item, view, position, x, y)
    }

    override fun getListTopPadding(topInset: Int): Int =
        topInset + ActionBar.getCurrentActionBarHeight() - AndroidUtilities.dp(20f)
}
