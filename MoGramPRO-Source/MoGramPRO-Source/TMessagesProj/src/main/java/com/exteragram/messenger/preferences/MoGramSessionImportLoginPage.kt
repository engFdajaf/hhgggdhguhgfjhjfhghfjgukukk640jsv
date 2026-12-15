/*
 * Full-page session import login. Replaces the old floating dialog.
 * Licensed with the rest of this application under its project terms.
 */
package com.exteragram.messenger.preferences

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

interface MoGramSessionImportListener {
    fun onSessionStringEntered(session: String)
    fun onSessionFilePicked(uri: Uri)
}

class MoGramSessionImportLoginPage : BasePreferencesActivity() {

    private enum class Item { INPUT, PICK_FILE, IMPORT }

    var importListener: MoGramSessionImportListener? = null

    private var inputView: EditTextBoldCursor? = null
    override fun getTitle(): String = getString(R.string.MoGramSessionLogin)

    private fun obtainInput(context: Context): View {
        inputView?.let { return it }
        val field = EditTextBoldCursor(context)
        field.setTextSize(16f)
        field.setInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        field.setHint("1AgFm...  /  AbCD...x8=")
        field.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
        field.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText))
        field.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
        field.setPadding(AndroidUtilities.dp(21f), AndroidUtilities.dp(14f), AndroidUtilities.dp(21f), AndroidUtilities.dp(14f))
        field.gravity = android.view.Gravity.TOP or android.view.Gravity.START
        val container = FrameLayout(context)
        container.addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(120f)))
        inputView = field
        return container
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asShadow(getString(R.string.MoGramSessionLoginInfo)))
        items.add(UItem.asHeader(getString(R.string.MoGramLoginCredentialsHeader)))
        items.add(UItem.asFullyCustom(obtainInput(context)))
        items.add(uButton(
            Item.PICK_FILE,
            getString(R.string.MoGramSessionPickFile),
            R.drawable.msg_filled_reply_files,
            subtext = getString(R.string.MoGramSessionPickFileSub),
        ))
        items.add(UItem.asHeader(getString(R.string.MoGramLoginActionHeader)))
        items.add(uButton(
            Item.IMPORT,
            getString(R.string.MoGramSessionLoginImport),
            R.drawable.msg_add,
            accent = true,
        ))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            Item.PICK_FILE.ordinal + 1 -> pickFile()
            Item.IMPORT.ordinal + 1 -> importString()
        }
    }

    private fun pickFile() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            intent.addCategory(Intent.CATEGORY_OPENABLE)
            intent.type = "*/*"
            startActivityForResult(intent, REQUEST_CODE_FILE)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    private fun importString() {
        val field = inputView ?: return
        val text = field.text.toString().trim()
        if (text.isEmpty()) {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.MoGramSessionBadFormat)).show()
            return
        }
        val parsed = com.exteragram.messenger.utils.MoGramSessionImport.parseString(text)
        if (parsed == null) {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.MoGramSessionBadFormat)).show()
            return
        }
        AndroidUtilities.hideKeyboard(field)
        importListener?.onSessionStringEntered(text)
    }

    override fun onActivityResultFragment(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResultFragment(requestCode, resultCode, data)
        if (requestCode == REQUEST_CODE_FILE) {
            if (resultCode == android.app.Activity.RESULT_OK && data != null && data.data != null) {
                importListener?.onSessionFilePicked(data.data!!)
            }
        }
    }

    override fun onFragmentDestroy() {
        inputView?.let { AndroidUtilities.hideKeyboard(it) }
        super.onFragmentDestroy()
    }

    private companion object {
        const val REQUEST_CODE_FILE = 73171
    }
}
