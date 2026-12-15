/*
 * Full-page bot token login, official Telegram input-screen style.
 * Licensed with the rest of this application under its project terms.
 */
package com.exteragram.messenger.preferences

import android.content.Context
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
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.TextCell
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.OutlineTextContainerView

interface MoGramTokenLoginListener {
    fun onTokenEntered(token: String)
}

class MoGramBotTokenLoginPage : BaseFragment() {

    var tokenListener: MoGramTokenLoginListener? = null

    private lateinit var outlineView: OutlineTextContainerView
    private lateinit var tokenField: EditTextBoldCursor
    private var errorRunnable: Runnable? = null

    private fun d(v: Float): Int = AndroidUtilities.dp(v)

    override fun createView(context: Context): View {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back)
        actionBar.setAllowOverlayTitle(false)
        actionBar.createMenu().addItemWithWidth(
            DONE_ITEM, R.drawable.ic_ab_done, d(56f),
            getString(R.string.MoGramBotLogin)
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
        titleView.text = getString(R.string.MoGramBotLogin)
        titleView.gravity = Gravity.CENTER
        titleView.setLineSpacing(d(2f).toFloat(), 1.0f)
        titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
        content.addView(titleView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val subtitleView = TextView(context)
        subtitleView.text = getString(R.string.MoGramBotLoginInfo)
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
        outlineView.setText(getString(R.string.MoGramLoginTokenLabel))

        tokenField = EditTextBoldCursor(context)
        tokenField.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        tokenField.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
        tokenField.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText6))
        tokenField.setCursorSize(d(20f))
        tokenField.setCursorWidth(1.5f)
        tokenField.setPadding(d(4f), 0, 0, 0)
        tokenField.setInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        tokenField.setSingleLine(true)
        tokenField.setMaxLines(1)
        tokenField.setGravity(Gravity.CENTER_VERTICAL or Gravity.START)
        tokenField.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI)
        tokenField.setBackground(null)
        tokenField.hint = "123456:ABC-DEF..."
        tokenField.setOnFocusChangeListener { _, focused ->
            outlineView.animateSelection(focused, focused || !tokenField.text.isNullOrEmpty())
        }
        tokenField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (s == null || s.length < 4) return
                clearError()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        tokenField.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }
        val fieldWrap = LinearLayout(context)
        fieldWrap.orientation = LinearLayout.HORIZONTAL
        fieldWrap.gravity = Gravity.CENTER_VERTICAL
        fieldWrap.addView(tokenField, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, d(36f)
        ).apply { setMargins(d(12f), 0, d(12f), 0) })
        outlineView.addView(fieldWrap, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, d(36f), Gravity.CENTER_VERTICAL
        ).apply { setMargins(d(16f), d(8f), d(16f), d(8f)) })
        outlineView.attachEditText(tokenField)
        content.addView(outlineView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, d(58f)
        ).apply { setMargins(0, d(24f), 0, 0) })

        val pasteCell = TextCell(context)
        pasteCell.setTextAndIcon(getString(R.string.MoGramLoginPaste), R.drawable.msg_copy, false)
        pasteCell.setOnClickListener { pasteFromClipboard() }
        content.addView(pasteCell, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, d(48f)
        ).apply { setMargins(-d(16f), d(8f), -d(16f), 0) })

        tokenField.post { tokenField.requestFocus() }
        return fragmentView
    }

    private fun pasteFromClipboard() {
        val text = clipboardText()
        if (text.isNullOrEmpty()) {
            return
        }
        tokenField.setText(text.trim())
        tokenField.setSelection(tokenField.length())
        outlineView.animateSelection(tokenField.hasFocus(), true)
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

    private fun showError() {
        clearError()
        outlineView.animateError(1f)
        BulletinFactory.of(this).createErrorBulletin(getString(R.string.MoGramBotLoginBadToken)).show()
        val r = Runnable { outlineView.animateError(0f) }
        errorRunnable = r
        AndroidUtilities.runOnUIThread(r, 1800)
    }

    private fun submit() {
        val token = tokenField.text.toString().trim()
        if (token.isEmpty() || !token.contains(":")) {
            showError()
            return
        }
        AndroidUtilities.hideKeyboard(tokenField)
        tokenListener?.onTokenEntered(token)
    }

    override fun onFragmentDestroy() {
        AndroidUtilities.hideKeyboard(tokenField)
        super.onFragmentDestroy()
    }

    private companion object {
        const val DONE_ITEM = 1000
    }
}
