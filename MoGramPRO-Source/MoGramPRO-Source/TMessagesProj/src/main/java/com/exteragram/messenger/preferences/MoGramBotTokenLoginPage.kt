/*
 * Full-page bot token login. Replaces the old floating dialog.
 * Licensed with the rest of this application under its project terms.
 */
package com.exteragram.messenger.preferences

import android.content.Context
import android.text.InputType
import android.view.View
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

interface MoGramTokenLoginListener {
    fun onTokenEntered(token: String)
}

class MoGramBotTokenLoginPage : BasePreferencesActivity() {

    private enum class Item { INPUT, LOGIN }

    var tokenListener: MoGramTokenLoginListener? = null

    private var inputView: EditTextBoldCursor? = null
    override fun getTitle(): String = getString(R.string.MoGramBotLogin)

    private fun obtainInput(context: Context): EditTextBoldCursor {
        inputView?.let { return it }
        val field = EditTextBoldCursor(context)
        field.setTextSize(18f)
        field.setInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        field.setHint("123456:ABC-DEF...")
        field.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
        field.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText))
        field.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
        field.setSingleLine(true)
        field.setPadding(AndroidUtilities.dp(21f), AndroidUtilities.dp(12f), AndroidUtilities.dp(21f), AndroidUtilities.dp(12f))
        field.minHeight = AndroidUtilities.dp(48f)
        inputView = field
        return field
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asShadow(getString(R.string.MoGramBotLoginInfo)))
        items.add(UItem.asHeader(getString(R.string.MoGramLoginCredentialsHeader)))
        items.add(UItem.asFullyCustom(obtainInput(context)))
        items.add(UItem.asShadow(getString(R.string.MoGramLoginTokenHint)))
        items.add(uButton(
            Item.LOGIN,
            getString(R.string.MoGramBotLogin),
            R.drawable.msg_bot,
            accent = true,
        ))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id != Item.LOGIN.ordinal + 1) {
            return
        }
        val field = inputView ?: return
        val token = field.text.toString().trim()
        if (token.isEmpty() || !token.contains(":")) {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.MoGramBotLoginBadToken)).show()
            return
        }
        AndroidUtilities.hideKeyboard(field)
        tokenListener?.onTokenEntered(token)
    }

    override fun onFragmentDestroy() {
        inputView?.let { AndroidUtilities.hideKeyboard(it) }
        super.onFragmentDestroy()
    }
}
