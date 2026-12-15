/*
 * Copyright @exteraGram, 2022-2026
 * Licensed under the GNU GPL v. 3 or later with the additional terms in ADDITIONAL_TERMS.md.
 */
package com.exteragram.messenger.preferences

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.EditText
import com.exteragram.messenger.api.MoGramApiClient
import com.exteragram.messenger.api.MoGramApiPreferences
import com.exteragram.messenger.api.MoGramApiScope
import com.exteragram.messenger.api.MoGramApiIdentityStore
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.ArrayList

/** Settings for API enrollment and local opt-in scopes. Command execution is deliberately not implicit. */
class DeveloperApiActivity : BasePreferencesActivity() {
    private enum class Item { ENABLE, ACCOUNTS, PHONES, CHATS, MESSAGES, NAME, BIO, PHOTO, LOGOUT, SERVER, CONNECT, SHOW_KEY }

    override fun getTitle(): String = getString(R.string.SgramDeveloperApiTitle)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asShadow(getString(R.string.SgramDeveloperApiIntro)))
        items.add(UItem.asShadow(getString(R.string.SgramDeveloperApiExecutionDisabled)))
        items.add(uCheck(Item.ENABLE, getString(R.string.SgramDeveloperApiEnabled), MoGramApiPreferences.isEnabled(context)))
        items.add(uCheck(Item.ACCOUNTS, getString(R.string.SgramDeveloperApiAccounts), scope(MoGramApiScope.ACCOUNT_LIST)))
        items.add(uCheck(Item.PHONES, getString(R.string.SgramDeveloperApiPhones), scope(MoGramApiScope.PHONE_NUMBERS)))
        items.add(uCheck(Item.CHATS, getString(R.string.SgramDeveloperApiChats), scope(MoGramApiScope.CHAT_LIST)))
        items.add(uCheck(Item.MESSAGES, getString(R.string.SgramDeveloperApiMessages), scope(MoGramApiScope.MESSAGE_READ)))
        items.add(uCheck(Item.NAME, getString(R.string.SgramDeveloperApiName), scope(MoGramApiScope.PROFILE_NAME)))
        items.add(uCheck(Item.BIO, getString(R.string.SgramDeveloperApiBio), scope(MoGramApiScope.PROFILE_BIO)))
        items.add(uCheck(Item.PHOTO, getString(R.string.SgramDeveloperApiPhoto), scope(MoGramApiScope.PROFILE_PHOTO)))
        items.add(uCheck(Item.LOGOUT, getString(R.string.SgramDeveloperApiLogout), scope(MoGramApiScope.LOCAL_LOGOUT)))
        items.add(uButton(Item.SERVER, getString(R.string.SgramDeveloperApiUrl), value = MoGramApiPreferences.getServerUrl(context)))
        items.add(uButton(Item.CONNECT, getString(R.string.SgramDeveloperApiRegister)))
        if (MoGramApiIdentityStore.readSecret(context, MoGramApiClient.SECRET_DEVELOPER_API_KEY) != null) {
            items.add(uButton(Item.SHOW_KEY, getString(R.string.SgramDeveloperApiCopyToken)))
        }
        items.add(UItem.asShadow(getString(R.string.SgramDeveloperApiTlsWarning)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            Item.ENABLE.ordinal + 1 -> toggle(item, null, !MoGramApiPreferences.isEnabled(context))
            Item.ACCOUNTS.ordinal + 1 -> toggle(item, MoGramApiScope.ACCOUNT_LIST, !scope(MoGramApiScope.ACCOUNT_LIST))
            Item.PHONES.ordinal + 1 -> toggle(item, MoGramApiScope.PHONE_NUMBERS, !scope(MoGramApiScope.PHONE_NUMBERS))
            Item.CHATS.ordinal + 1 -> toggle(item, MoGramApiScope.CHAT_LIST, !scope(MoGramApiScope.CHAT_LIST))
            Item.MESSAGES.ordinal + 1 -> toggle(item, MoGramApiScope.MESSAGE_READ, !scope(MoGramApiScope.MESSAGE_READ))
            Item.NAME.ordinal + 1 -> toggle(item, MoGramApiScope.PROFILE_NAME, !scope(MoGramApiScope.PROFILE_NAME))
            Item.BIO.ordinal + 1 -> toggle(item, MoGramApiScope.PROFILE_BIO, !scope(MoGramApiScope.PROFILE_BIO))
            Item.PHOTO.ordinal + 1 -> toggle(item, MoGramApiScope.PROFILE_PHOTO, !scope(MoGramApiScope.PROFILE_PHOTO))
            Item.LOGOUT.ordinal + 1 -> toggle(item, MoGramApiScope.LOCAL_LOGOUT, !scope(MoGramApiScope.LOCAL_LOGOUT))
            Item.SERVER.ordinal + 1 -> prompt(getString(R.string.SgramDeveloperApiUrl), MoGramApiPreferences.getServerUrl(context)) { value ->
                if (!MoGramApiPreferences.isValidServerUrl(value)) return@prompt
                MoGramApiPreferences.setServerUrl(context, value)
                listView.adapter.update(true)
            }
            Item.CONNECT.ordinal + 1 -> beginEnrollment()
            Item.SHOW_KEY.ordinal + 1 -> showDeveloperKey()
        }
    }

    private fun scope(value: MoGramApiScope) = MoGramApiPreferences.isScopeEnabled(context, value)

    private fun toggle(item: UItem, value: MoGramApiScope?, enabled: Boolean) {
        if (value == null) MoGramApiPreferences.setEnabled(context, enabled)
        else MoGramApiPreferences.setScopeEnabled(context, value, enabled)
        item.setChecked(enabled)
        listView.adapter.update(true)
    }

    private fun beginEnrollment() {
        prompt(getString(R.string.SgramDeveloperApiBoxPinPrompt), "") { boxKey ->
            prompt(getString(R.string.SgramDeveloperApiSignPinPrompt), "") { signingKey ->
                prompt(getString(R.string.SgramDeveloperApiEnrollmentCode), "") { code ->
                    val activity = parentActivity ?: return@prompt
                    Thread({
                        try {
                            val result = MoGramApiClient(context, MoGramApiPreferences.getServerUrl(context))
                                .enroll(code, boxKey, signingKey)
                            AndroidUtilities.runOnUIThread {
                                if (!activity.isFinishing) showOneTimeKey(result.developerApiKey)
                                if (fragmentView != null) listView.adapter.update(true)
                            }
                        } catch (error: Throwable) {
                            val detail = error.localizedMessage ?: "Enrollment failed"
                            AndroidUtilities.runOnUIThread {
                                if (!activity.isFinishing) AlertDialog.Builder(activity)
                                    .setTitle(getString(R.string.SgramDeveloperApiTitle))
                                    .setMessage(detail)
                                    .setPositiveButton(android.R.string.ok, null)
                                    .show()
                            }
                        }
                    }, "mogram-api-enroll").start()
                }
            }
        }
    }

    private fun showDeveloperKey() {
        val key = MoGramApiIdentityStore.readSecret(context, MoGramApiClient.SECRET_DEVELOPER_API_KEY) ?: return
        showOneTimeKey(key)
    }

    private fun showOneTimeKey(key: String) {
        val activity = parentActivity ?: return
        AlertDialog.Builder(activity)
            .setTitle(getString(R.string.SgramDeveloperApiCopyToken))
            .setMessage(key)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.copy) { _, _ -> AndroidUtilities.addToClipboard(key) }
            .show()
    }

    private fun prompt(title: String, initial: String, callback: (String) -> Unit) {
        val input = EditText(context).apply { setText(initial); setSingleLine(true) }
        AlertDialog.Builder(context)
            .setTitle(title)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> callback(input.text.toString().trim()) }
            .show()
    }
}
