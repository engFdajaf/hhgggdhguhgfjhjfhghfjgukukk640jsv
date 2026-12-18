/*
 * Full-page session import login, official Telegram input-screen style.
 * Licensed with the rest of this application under its project terms.
 */
package com.exteragram.messenger.preferences

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.TextCell
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.OutlineTextContainerView

interface MoGramSessionImportListener {
    fun onSessionStringEntered(session: String)
    fun onSessionFilePicked(uri: Uri)
    fun onTdataFolderPicked(uri: Uri)
}

class MoGramSessionImportLoginPage : BaseFragment() {

    var importListener: MoGramSessionImportListener? = null

    private lateinit var outlineView: OutlineTextContainerView
    private lateinit var sessionField: EditTextBoldCursor
    private var errorRunnable: Runnable? = null

    private fun d(v: Float): Int = AndroidUtilities.dp(v)

    override fun createView(context: Context): View {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back)
        actionBar.setAllowOverlayTitle(false)
        actionBar.createMenu().addItemWithWidth(
            DONE_ITEM, R.drawable.ic_ab_done, d(56f),
            getString(R.string.MoGramSessionLoginImport)
        )
        actionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                if (id == DONE_ITEM) {
                    submit()
                }
            }
        })

        val scroll = ScrollView(context)
        scroll.setFillViewport(true)
        val content = LinearLayout(context)
        content.orientation = LinearLayout.VERTICAL
        content.gravity = Gravity.CENTER
        content.setPadding(d(16f), 0, d(16f), d(24f))
        scroll.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        fragmentView = scroll

        val titleView = TextView(context)
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18f)
        titleView.typeface = AndroidUtilities.bold()
        titleView.text = getString(R.string.MoGramSessionLogin)
        titleView.gravity = Gravity.CENTER
        titleView.setLineSpacing(d(2f).toFloat(), 1.0f)
        titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
        content.addView(titleView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val subtitleView = TextView(context)
        subtitleView.text = getString(R.string.MoGramSessionLoginInfo)
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        subtitleView.gravity = Gravity.CENTER
        subtitleView.setLineSpacing(d(2f).toFloat(), 1.0f)
        subtitleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText6))
        subtitleView.setPadding(0, d(8f), 0, 0)
        content.addView(subtitleView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        outlineView = OutlineTextContainerView(context)
        outlineView.setClipChildren(false)
        outlineView.setClipToPadding(false)
        outlineView.setText(getString(R.string.MoGramLoginSessionLabel))

        sessionField = EditTextBoldCursor(context)
        sessionField.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        sessionField.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
        sessionField.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText6))
        sessionField.setCursorSize(d(20f))
        sessionField.setCursorWidth(1.5f)
        sessionField.setPadding(d(4f), d(8f), 0, 0)
        sessionField.setInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        sessionField.setGravity(Gravity.TOP or Gravity.START)
        sessionField.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI)
        sessionField.setBackground(null)
        sessionField.hint = "1AgFm...  /  AbCD...x8="
        sessionField.setOnFocusChangeListener { _, focused ->
            outlineView.animateSelection(focused, focused || !sessionField.text.isNullOrEmpty())
        }
        sessionField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (s == null || s.length < 8) return
                clearError()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        sessionField.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }
        outlineView.addView(sessionField, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.TOP
        ).apply { setMargins(d(12f), d(10f), d(12f), d(8f)) })
        outlineView.attachEditText(sessionField)
        content.addView(outlineView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, d(100f)
        ).apply { setMargins(0, d(24f), 0, 0) })

        val pasteCell = TextCell(context)
        pasteCell.setTextAndIcon(getString(R.string.MoGramLoginPaste), R.drawable.msg_copy, false)
        pasteCell.setOnClickListener { pasteFromClipboard() }
        content.addView(pasteCell, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, d(48f)
        ).apply { setMargins(-d(16f), 0, -d(16f), 0) })

        val pickFileCell = TextCell(context)
        pickFileCell.setTextAndIcon(getString(R.string.MoGramSessionPickFile), R.drawable.msg_filled_reply_files, false)
        pickFileCell.setOnClickListener { pickFile() }
        content.addView(pickFileCell, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, d(48f)
        ).apply { setMargins(-d(16f), 0, -d(16f), 0) })

        val pickFolderCell = TextCell(context)
        pickFolderCell.setTextAndIcon(getString(R.string.MoGramSessionPickFolder), R.drawable.msg_folders_archive, false)
        pickFolderCell.setOnClickListener { pickTdataFolder() }
        content.addView(pickFolderCell, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, d(48f)
        ).apply { setMargins(-d(16f), 0, -d(16f), 0) })

        val hintView = TextView(context)
        hintView.text = getString(R.string.MoGramSessionPickFileSub)
        hintView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
        hintView.gravity = Gravity.CENTER
        hintView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText6))
        hintView.setPadding(0, d(6f), 0, 0)
        content.addView(hintView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        sessionField.post { sessionField.requestFocus() }
        return fragmentView
    }

    private fun pasteFromClipboard() {
        val text = clipboardText()
        if (text.isNullOrEmpty()) {
            return
        }
        sessionField.setText(text.trim())
        sessionField.setSelection(sessionField.length())
    }

    private fun clipboardText(): String? {
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
        } catch (e: Exception) {
            null
        }
    }

    private fun clearError() {
        errorRunnable?.let { AndroidUtilities.cancelRunOnUIThread(it) }
        errorRunnable = null
        outlineView.animateError(0f)
    }

    private fun showError(message: String) {
        clearError()
        outlineView.animateError(1f)
        BulletinFactory.of(this).createErrorBulletin(message).show()
        val r = Runnable { outlineView.animateError(0f) }
        errorRunnable = r
        AndroidUtilities.runOnUIThread(r, 1800)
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

    private fun pickTdataFolder() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            startActivityForResult(intent, REQUEST_CODE_TDATA_FOLDER)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    private fun submit() {
        val text = sessionField.text.toString().trim()
        if (text.isEmpty() || com.exteragram.messenger.utils.MoGramSessionImport.parseString(text) == null) {
            showError(getString(R.string.MoGramSessionBadFormat))
            return
        }
        AndroidUtilities.hideKeyboard(sessionField)
        importListener?.onSessionStringEntered(text)
    }

    override fun onActivityResultFragment(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResultFragment(requestCode, resultCode, data)
        if (requestCode == REQUEST_CODE_FILE) {
            if (resultCode == Activity.RESULT_OK && data != null && data.data != null) {
                importListener?.onSessionFilePicked(data.data!!)
            }
        } else if (requestCode == REQUEST_CODE_TDATA_FOLDER) {
            if (resultCode == Activity.RESULT_OK && data != null && data.data != null) {
                importListener?.onTdataFolderPicked(data.data!!)
            }
        }
    }

    override fun onFragmentDestroy() {
        AndroidUtilities.hideKeyboard(sessionField)
        super.onFragmentDestroy()
    }

    private companion object {
        const val DONE_ITEM = 1000
        const val REQUEST_CODE_FILE = 73171
        const val REQUEST_CODE_TDATA_FOLDER = 73173
    }
}
