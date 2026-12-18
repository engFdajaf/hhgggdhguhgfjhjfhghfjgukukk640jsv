/*
 * Copyright @exteraGram, 2022-2026
 * Licensed under the GNU GPL v. 3 or later with the additional terms in ADDITIONAL_TERMS.md.
 */
package com.exteragram.messenger.preferences

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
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

/** Settings for API enrollment and local opt-in scopes. Light card design, BotFather-token style values. */
class DeveloperApiActivity : BasePreferencesActivity() {
    private enum class Item { ENABLE, ACCOUNTS, PHONES, CHATS, MESSAGES, NAME, BIO, PHOTO, LOGOUT }

    override fun getTitle(): String = getString(R.string.SgramDeveloperApiTitle)

    private fun hasKey(): Boolean =
        MoGramApiIdentityStore.readSecret(context, MoGramApiClient.SECRET_DEVELOPER_API_KEY) != null

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asShadow(getString(R.string.SgramDeveloperApiIntro)))

        items.add(UItem.asCustom(buildKeyCard()))
        items.add(UItem.asCustom(buildServerCard()))

        if (hasKey()) {
            items.add(UItem.asCustom(buildPinnedKeysCard()))
            items.add(UItem.asCustom(buildActionsCard(true)))
        } else {
            items.add(UItem.asCustom(buildActionsCard(false)))
        }

        items.add(UItem.asHeader(getString(R.string.SgramDeveloperApiScopesHeader)))
        items.add(uCheck(Item.ENABLE, getString(R.string.SgramDeveloperApiEnabled),
            MoGramApiPreferences.isEnabled(context)))
        items.add(uCheck(Item.ACCOUNTS, getString(R.string.SgramDeveloperApiAccounts), scope(MoGramApiScope.ACCOUNT_LIST)))
        items.add(uCheck(Item.PHONES, getString(R.string.SgramDeveloperApiPhones), scope(MoGramApiScope.PHONE_NUMBERS)))
        items.add(uCheck(Item.CHATS, getString(R.string.SgramDeveloperApiChats), scope(MoGramApiScope.CHAT_LIST)))
        items.add(uCheck(Item.MESSAGES, getString(R.string.SgramDeveloperApiMessages), scope(MoGramApiScope.MESSAGE_READ)))
        items.add(uCheck(Item.NAME, getString(R.string.SgramDeveloperApiName), scope(MoGramApiScope.PROFILE_NAME)))
        items.add(uCheck(Item.BIO, getString(R.string.SgramDeveloperApiBio), scope(MoGramApiScope.PROFILE_BIO)))
        items.add(uCheck(Item.PHOTO, getString(R.string.SgramDeveloperApiPhoto), scope(MoGramApiScope.PROFILE_PHOTO)))
        items.add(uCheck(Item.LOGOUT, getString(R.string.SgramDeveloperApiLogout), scope(MoGramApiScope.LOCAL_LOGOUT)))

        items.add(UItem.asShadow(getString(R.string.SgramDeveloperApiTlsWarning)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val scope = when (item.id) {
            Item.ENABLE.ordinal + 1 -> null
            Item.ACCOUNTS.ordinal + 1 -> MoGramApiScope.ACCOUNT_LIST
            Item.PHONES.ordinal + 1 -> MoGramApiScope.PHONE_NUMBERS
            Item.CHATS.ordinal + 1 -> MoGramApiScope.CHAT_LIST
            Item.MESSAGES.ordinal + 1 -> MoGramApiScope.MESSAGE_READ
            Item.NAME.ordinal + 1 -> MoGramApiScope.PROFILE_NAME
            Item.BIO.ordinal + 1 -> MoGramApiScope.PROFILE_BIO
            Item.PHOTO.ordinal + 1 -> MoGramApiScope.PROFILE_PHOTO
            Item.LOGOUT.ordinal + 1 -> MoGramApiScope.LOCAL_LOGOUT
            else -> return
        }
        if (scope == null) {
            MoGramApiPreferences.setEnabled(context, !MoGramApiPreferences.isEnabled(context))
            item.setChecked(MoGramApiPreferences.isEnabled(context))
        } else {
            val enabled = !scope(scope)
            MoGramApiPreferences.setScopeEnabled(context, scope, enabled)
            item.setChecked(enabled)
        }
        listView.adapter.update(true)
    }

    private fun scope(value: MoGramApiScope) = MoGramApiPreferences.isScopeEnabled(context, value)

    // ============================ light card builders ============================

    private fun dp(value: Float): Int = AndroidUtilities.dp(value)

    private fun roundBackground(fillColor: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 0f): GradientDrawable {
        val drawable = GradientDrawable()
        drawable.setColor(fillColor)
        drawable.cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != 0) {
            drawable.setStroke(dp(strokeDp), strokeColor)
        }
        return drawable
    }

    private fun cardContainer(): LinearLayout {
        val card = LinearLayout(context)
        card.orientation = LinearLayout.VERTICAL
        card.background = roundBackground(Color.WHITE, 16f, 0xFFE7EBF2.toInt(), 1f)
        val pad = dp(14f)
        card.setPadding(pad, pad, pad, pad)
        return card
    }

    private fun labelRow(title: String, dotColor: Int): LinearLayout {
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val dot = View(context)
        dot.background = roundBackground(dotColor, 4f)
        row.addView(dot, LinearLayout.LayoutParams(dp(8f), dp(8f)))
        val label = TextView(context)
        label.text = title
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14.5f)
        label.setTypeface(Typeface.DEFAULT_BOLD)
        label.setTextColor(0xFF101828.toInt())
        label.setSingleLine(true)
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp.marginStart = dp(8f)
        row.addView(label, lp)
        return row
    }

    private fun valueBox(text: String): TextView {
        val box = TextView(context)
        box.text = text
        box.typeface = Typeface.MONOSPACE
        box.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f)
        box.setTextColor(0xFF1D2939.toInt())
        box.background = roundBackground(0xFFF4F6FA.toInt(), 12f, 0xFFE4E9F1.toInt(), 1f)
        box.setLineSpacing(0f, 1.35f)
        val pad = dp(11f)
        box.setPadding(pad, pad, pad, pad)
        box.layoutDirection = View.LAYOUT_DIRECTION_LTR
        box.textDirection = View.TEXT_DIRECTION_LTR
        return box
    }

    private fun pillButton(text: String, bg: Int, fg: Int): TextView {
        val button = TextView(context)
        button.text = text
        button.gravity = Gravity.CENTER
        button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f)
        button.setTypeface(Typeface.DEFAULT_BOLD)
        button.setTextColor(fg)
        button.background = roundBackground(bg, 12f)
        button.setPadding(dp(16f), 0, dp(16f), 0)
        button.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        return button
    }

    private fun buildKeyCard(): LinearLayout {
        val card = cardContainer()
        card.addView(labelRow(getString(R.string.SgramDeveloperApiCardKey),
            if (hasKey()) 0xFF2F7CF6.toInt() else 0xFF98A2B3.toInt()))
        val key = MoGramApiIdentityStore.readSecret(context, MoGramApiClient.SECRET_DEVELOPER_API_KEY)
        val valueBox = valueBox(key ?: getString(R.string.SgramDeveloperApiNotConnected))
        val boxLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        boxLp.topMargin = dp(10f)
        card.addView(valueBox, boxLp)
        if (key != null) {
            val row = LinearLayout(context)
            row.orientation = LinearLayout.HORIZONTAL
            val copy = pillButton(getString(R.string.SgramDeveloperApiCopy), 0xFFEEF4FF.toInt(), 0xFF2F7CF6.toInt())
            copy.setOnClickListener {
                AndroidUtilities.addToClipboard(key)
                android.widget.Toast.makeText(context, getString(R.string.SgramDeveloperApiCopied), android.widget.Toast.LENGTH_SHORT).show()
            }
            row.addView(copy, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38f)))
            val hint = TextView(context)
            hint.text = getString(R.string.SgramDeveloperApiKeyStored)
            hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
            hint.setTextColor(0xFF98A2B3.toInt())
            val hintLp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            hintLp.marginStart = dp(12f)
            hint.gravity = Gravity.CENTER_VERTICAL
            row.addView(hint, hintLp)
            val rowLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            rowLp.topMargin = dp(10f)
            card.addView(row, rowLp)
        }
        return card
    }

    private fun buildServerCard(): LinearLayout {
        val card = cardContainer()
        card.addView(labelRow(getString(R.string.SgramDeveloperApiCardServer), 0xFF12B76A.toInt()))
        val valueBox = valueBox(MoGramApiPreferences.getServerUrl(context))
        val boxLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        boxLp.topMargin = dp(10f)
        card.addView(valueBox, boxLp)
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        val edit = pillButton(getString(R.string.SgramDeveloperApiEdit), 0xFFEEF4FF.toInt(), 0xFF2F7CF6.toInt())
        edit.setOnClickListener {
            prompt(getString(R.string.SgramDeveloperApiUrl), MoGramApiPreferences.getServerUrl(context),
                inputType = InputType.TYPE_TEXT_VARIATION_URI) { value ->
                if (!MoGramApiPreferences.isValidServerUrl(value)) return@prompt
                MoGramApiPreferences.setServerUrl(context, value)
                listView.adapter.update(true)
            }
        }
        row.addView(edit, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38f)))
        val hint = TextView(context)
        hint.text = getString(R.string.SgramDeveloperApiUrlHint)
        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
        hint.setTextColor(0xFF98A2B3.toInt())
        val hintLp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        hintLp.marginStart = dp(12f)
        hint.gravity = Gravity.CENTER_VERTICAL
        row.addView(hint, hintLp)
        val rowLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        rowLp.topMargin = dp(10f)
        card.addView(row, rowLp)
        return card
    }

    private fun buildPinnedKeysCard(): LinearLayout {
        val card = cardContainer()
        card.addView(labelRow(getString(R.string.SgramDeveloperApiCardBox), 0xFF2F7CF6.toInt()))
        val boxKey = valueBox(
            MoGramApiIdentityStore.readSecret(context, MoGramApiClient.SECRET_SERVER_BOX_KEY)
                ?: getString(R.string.SgramDeveloperApiNotConnected)
        )
        val boxLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        boxLp.topMargin = dp(10f)
        card.addView(boxKey, boxLp)

        val signLabel = labelRow(getString(R.string.SgramDeveloperApiCardSign), 0xFF12B76A.toInt())
        val signLabelLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        signLabelLp.topMargin = dp(14f)
        card.addView(signLabel, signLabelLp)
        val signKey = valueBox(
            MoGramApiIdentityStore.readSecret(context, MoGramApiClient.SECRET_SERVER_SIGN_KEY)
                ?: getString(R.string.SgramDeveloperApiNotConnected)
        )
        val signLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        signLp.topMargin = dp(10f)
        card.addView(signKey, signLp)
        return card
    }

    private fun buildActionsCard(connected: Boolean): LinearLayout {
        val card = cardContainer()
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val connect = pillButton(
            if (connected) getString(R.string.SgramDeveloperApiRegister) else getString(R.string.SgramDeveloperApiRegister),
            0xFF2F7CF6.toInt(), Color.WHITE
        )
        connect.setOnClickListener { beginEnrollment() }
        row.addView(connect, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(42f)))

        val secret = pillButton(getString(R.string.SgramDeveloperApiGenerateSecret), 0xFFEEF4FF.toInt(), 0xFF2F7CF6.toInt())
        secret.setOnClickListener { generateSecretKey() }
        val secretLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(42f))
        secretLp.marginStart = dp(8f)
        row.addView(secret, secretLp)

        if (connected) {
            val revoke = pillButton(getString(R.string.SgramDeveloperApiRevoke), 0xFFFDECEC.toInt(), 0xFFD92D20.toInt())
            revoke.setOnClickListener { confirmRevoke() }
            val revokeLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(42f))
            revokeLp.marginStart = dp(8f)
            row.addView(revoke, revokeLp)
        }
        card.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return card
    }

    // ============================ actions ============================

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
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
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
