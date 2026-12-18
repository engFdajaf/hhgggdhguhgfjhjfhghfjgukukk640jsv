/*
 * Copyright @exteraGram, 2022-2026
 * Licensed under the GNU GPL v. 3 or later with the additional terms in ADDITIONAL_TERMS.md.
 */
package com.exteragram.messenger.preferences

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import com.exteragram.messenger.api.MoGramApiClient
import com.exteragram.messenger.api.MoGramApiPreferences
import com.exteragram.messenger.api.MoGramApiScope
import com.exteragram.messenger.api.MoGramApiIdentityStore
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.ArrayList

/** Settings for API enrollment and local opt-in scopes. Command execution is deliberately not implicit. */
class DeveloperApiActivity : BasePreferencesActivity() {
    private enum class Item { ENABLE, ACCOUNTS, PHONES, CHATS, MESSAGES, NAME, BIO, PHOTO, LOGOUT, SERVER, CONNECT, GENERATE_SECRET, SHOW_KEY, REVOKE }

    override fun getTitle(): String = getString(R.string.SgramDeveloperApiTitle)

    private fun hasKey(): Boolean =
        MoGramApiIdentityStore.readSecret(context, MoGramApiClient.SECRET_DEVELOPER_API_KEY) != null

    private fun keySuffix(): String? {
        val key = MoGramApiIdentityStore.readSecret(context, MoGramApiClient.SECRET_DEVELOPER_API_KEY) ?: return null
        return "••••" + key.takeLast(4)
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asShadow(getString(R.string.SgramDeveloperApiIntro)))

        items.add(UItem.asHeader(getString(R.string.SgramDeveloperApiStatusHeader)))
        items.add(uCheck(Item.ENABLE, getString(R.string.SgramDeveloperApiEnabled),
            MoGramApiPreferences.isEnabled(context), icon = R.drawable.msg_bot))

        items.add(UItem.asHeader(getString(R.string.SgramDeveloperApiScopesHeader)))
        items.add(uCheck(Item.ACCOUNTS, getString(R.string.SgramDeveloperApiAccounts), scope(MoGramApiScope.ACCOUNT_LIST), icon = R.drawable.msg_channel))
        items.add(uCheck(Item.PHONES, getString(R.string.SgramDeveloperApiPhones), scope(MoGramApiScope.PHONE_NUMBERS), icon = R.drawable.msg_contact))
        items.add(uCheck(Item.CHATS, getString(R.string.SgramDeveloperApiChats), scope(MoGramApiScope.CHAT_LIST), icon = R.drawable.msg_message))
        items.add(uCheck(Item.MESSAGES, getString(R.string.SgramDeveloperApiMessages), scope(MoGramApiScope.MESSAGE_READ), icon = R.drawable.msg_media))
        items.add(uCheck(Item.NAME, getString(R.string.SgramDeveloperApiName), scope(MoGramApiScope.PROFILE_NAME), icon = R.drawable.msg_mention))
        items.add(uCheck(Item.BIO, getString(R.string.SgramDeveloperApiBio), scope(MoGramApiScope.PROFILE_BIO), icon = R.drawable.msg_edit))
        items.add(uCheck(Item.PHOTO, getString(R.string.SgramDeveloperApiPhoto), scope(MoGramApiScope.PROFILE_PHOTO), icon = R.drawable.msg_camera))
        items.add(uCheck(Item.LOGOUT, getString(R.string.SgramDeveloperApiLogout), scope(MoGramApiScope.LOCAL_LOGOUT), icon = R.drawable.msg_block))

        items.add(UItem.asHeader(getString(R.string.SgramDeveloperApiServerHeader)))
        items.add(uButton(Item.SERVER, getString(R.string.SgramDeveloperApiUrl),
            R.drawable.msg_link, value = MoGramApiPreferences.getServerUrl(context),
            subtext = getString(R.string.SgramDeveloperApiUrlHint),
            prioritizeTitleOverValue = true))
        items.add(uButton(Item.CONNECT, getString(R.string.SgramDeveloperApiRegister),
            R.drawable.msg_add,
            subtext = getString(R.string.SgramDeveloperApiRegisterHint)))
        items.add(uButton(Item.GENERATE_SECRET, getString(R.string.SgramDeveloperApiGenerateSecret),
            R.drawable.msg_fave,
            subtext = getString(R.string.SgramDeveloperApiGenerateSecretHint)))
        if (hasKey()) {
            val item = uButton(Item.SHOW_KEY, getString(R.string.SgramDeveloperApiCopyToken),
                R.drawable.msg_copy, value = keySuffix(),
                subtext = getString(R.string.SgramDeveloperApiKeyStored))
            items.add(item)
            items.add(uButton(Item.REVOKE, getString(R.string.SgramDeveloperApiRevoke),
                R.drawable.msg_block, red = true,
                subtext = getString(R.string.SgramDeveloperApiRevokeHint)))
        } else {
            items.add(uButton(Item.SHOW_KEY, getString(R.string.SgramDeveloperApiCopyToken),
                R.drawable.msg_copy, value = getString(R.string.SgramDeveloperApiNotConnected)))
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
            Item.SERVER.ordinal + 1 -> prompt(getString(R.string.SgramDeveloperApiUrl), MoGramApiPreferences.getServerUrl(context), inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI) { value ->
                if (!MoGramApiPreferences.isValidServerUrl(value)) return@prompt
                MoGramApiPreferences.setServerUrl(context, value)
                listView.adapter.update(true)
            }
            Item.CONNECT.ordinal + 1 -> beginEnrollment()
            Item.GENERATE_SECRET.ordinal + 1 -> generateSecretKey()
            Item.SHOW_KEY.ordinal + 1 -> showDeveloperKey()
            Item.REVOKE.ordinal + 1 -> confirmRevoke()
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
        val activity = parentActivity ?: return
        val holder = LinearLayout(activity)
        holder.orientation = LinearLayout.VERTICAL
        val pad = AndroidUtilities.dp(20f)
        holder.setPadding(pad, pad / 2, pad, 0)

        val boxKeyInput = makeInput(activity, getString(R.string.SgramDeveloperApiBoxPinPrompt))
        val signKeyInput = makeInput(activity, getString(R.string.SgramDeveloperApiSignPinPrompt))
        val codeInput = makeInput(activity, getString(R.string.SgramDeveloperApiEnrollmentCode))
        holder.addView(boxKeyInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        holder.addView(signKeyInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = AndroidUtilities.dp(12f) })
        holder.addView(codeInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = AndroidUtilities.dp(12f) })

        AlertDialog.Builder(activity)
            .setTitle(getString(R.string.SgramDeveloperApiRegister))
            .setView(holder)
            .setNegativeButton(getString(R.string.Cancel), null)
            .setPositiveButton(getString(R.string.SgramDeveloperApiRegister)) { _, _ ->
                runEnrollment(
                    boxKeyInput.text.toString().trim(),
                    signKeyInput.text.toString().trim(),
                    codeInput.text.toString().trim()
                )
            }
            .show()
    }

    private fun makeInput(activity: android.app.Activity, hint: String): EditText {
        val input = EditText(activity)
        input.hint = hint
        input.setSingleLine(true)
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 15f)
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack))
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint))
        input.background = null
        return input
    }

    private fun runEnrollment(code: String, boxKey: String, signingKey: String) {
        val activity = parentActivity ?: return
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

    private fun confirmRevoke() {
        val activity = parentActivity ?: return
        AlertDialog.Builder(activity)
            .setTitle(getString(R.string.SgramDeveloperApiRevoke))
            .setMessage(getString(R.string.SgramDeveloperApiRevokeConfirm))
            .setNegativeButton(getString(R.string.Cancel), null)
            .setPositiveButton(getString(R.string.SgramDeveloperApiRevoke)) { _, _ ->
                MoGramApiIdentityStore.deleteSecret(context, MoGramApiClient.SECRET_DEVELOPER_API_KEY)
                listView.adapter.update(true)
                org.telegram.ui.Components.BulletinFactory.of(this)
                    .createSimpleBulletin(R.drawable.msg_block, getString(R.string.SgramDeveloperApiRevoked))
                    .show()
            }
            .show()
    }

    private fun showDeveloperKey() {
        val key = MoGramApiIdentityStore.readSecret(context, MoGramApiClient.SECRET_DEVELOPER_API_KEY) ?: return
        showOneTimeKey(key)
    }

    private fun generateSecretKey() {
        val bytes = ByteArray(32)
        java.security.SecureRandom().nextBytes(bytes)
        val secret = buildString(bytes.size * 2) {
            val digits = "0123456789abcdef"
            for (byte in bytes) {
                val value = byte.toInt() and 0xff
                append(digits[value ushr 4])
                append(digits[value and 0x0f])
            }
        }
        java.util.Arrays.fill(bytes, 0)
        showOneTimeKey(secret)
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

    private fun prompt(title: String, initial: String, inputType: Int = InputType.TYPE_CLASS_TEXT, callback: (String) -> Unit) {
        val input = EditText(context).apply {
            setText(initial)
            setSingleLine(true)
            this.inputType = InputType.TYPE_CLASS_TEXT or inputType
        }
        AlertDialog.Builder(context)
            .setTitle(title)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> callback(input.text.toString().trim()) }
            .show()
    }
}
