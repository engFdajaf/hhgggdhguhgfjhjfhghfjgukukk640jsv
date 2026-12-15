/*
    MoGram PRO — Security audit log viewer.
    Access requires PIN/biometric. Shows the latest events, verifies the
    hash chain, exports the full log and allows a PIN-confirmed clear.
*/
package com.exteragram.messenger.preferences

import android.content.Intent
import android.graphics.Typeface
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.exteragram.messenger.utils.MoGramChatsPrivacy
import com.exteragram.messenger.utils.MoGramSecurityLog
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import java.util.Date

class MoGramSecurityLogActivity : BaseFragment() {

    private var opened = false
    private var listContainer: LinearLayout? = null

    override fun createView(context: android.content.Context): View {
        val listContainer = LinearLayout(context)
        this.listContainer = listContainer
        actionBar.setBackButtonImage(R.drawable.ic_ab_back)
        actionBar.setTitle(LocaleController.getString(R.string.MoGramSecurityLogTitle))
        actionBar.setAllowOverlayTitle(true)

        val scroll = ScrollView(context)
        scroll.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
        listContainer.orientation = LinearLayout.VERTICAL
        listContainer.setPadding(AndroidUtilities.dp(16f), AndroidUtilities.dp(8f), AndroidUtilities.dp(16f), AndroidUtilities.dp(24f))
        scroll.addView(listContainer, android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT))

        val header = LinearLayout(context)
        header.orientation = LinearLayout.HORIZONTAL
        header.setPadding(AndroidUtilities.dp(8f), AndroidUtilities.dp(12f), AndroidUtilities.dp(8f), 0)
        header.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
        header.addView(makeActionButton(context, LocaleController.getString(R.string.MoGramSecurityLogVerify)) { verifyChain() })
        header.addView(makeActionButton(context, LocaleController.getString(R.string.MoGramSecurityLogExport)) { exportLog() })
        header.addView(makeActionButton(context, LocaleController.getString(R.string.MoGramSecurityLogClear)) { confirmClear() })

        val root = LinearLayout(context)
        root.orientation = LinearLayout.VERTICAL
        root.addView(header, LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        return root
    }

    override fun onResume() {
        super.onResume()
        // Gate: require PIN/biometric before ever showing the log contents.
        if (!opened) {
            opened = true
            MoGramChatsPrivacy.requestAccess(this) { AndroidUtilities.runOnUIThread { reload() } }
        } else {
            reload()
        }
    }

    private fun makeActionButton(context: android.content.Context, text: String, action: () -> Unit): Button {
        val b = Button(context)
        b.text = text
        b.setAllCaps(false)
        b.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        b.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText))
        b.setBackgroundDrawable(null)
        b.setPadding(AndroidUtilities.dp(12f), AndroidUtilities.dp(8f), AndroidUtilities.dp(12f), AndroidUtilities.dp(8f))
        b.setOnClickListener { action() }
        return b
    }

    private fun reload() {
        val listContainer = this.listContainer ?: return
        listContainer.removeAllViews()
        val entries = MoGramSecurityLog.read(300)

        val chainOk = MoGramSecurityLog.verifyChain()
        val banner = TextView(context)
        banner.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        banner.setPadding(AndroidUtilities.dp(8f), AndroidUtilities.dp(8f), AndroidUtilities.dp(8f), AndroidUtilities.dp(8f))
        banner.text = LocaleController.getString(
            if (chainOk) R.string.MoGramSecurityLogIntegrityOk else R.string.MoGramSecurityLogIntegrityBad)
        banner.setTextColor(Theme.getColor(
            if (chainOk) Theme.key_windowBackgroundWhiteGreenText else Theme.key_text_RedRegular))
        listContainer.addView(banner)

        if (entries.isEmpty()) {
            val empty = TextView(context)
            empty.text = LocaleController.getString(R.string.MoGramSecurityLogEmpty)
            empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText))
            empty.gravity = Gravity.CENTER
            empty.setPadding(0, AndroidUtilities.dp(40f), 0, 0)
            listContainer.addView(empty)
            return
        }

        val df = DateFormat.getDateFormat(context)
        val tf = DateFormat.getTimeFormat(context)
        for (e in entries) {
            val row = LinearLayout(context)
            row.orientation = LinearLayout.VERTICAL
            row.setPadding(0, AndroidUtilities.dp(10f), 0, AndroidUtilities.dp(2f))
            val head = TextView(context)
            head.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            head.setTypeface(null, Typeface.BOLD)
            head.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
            head.text = eventTitle(e.type) + "  •  " + df.format(Date(e.ts)) + " " + tf.format(Date(e.ts)) +
                    "  •  " + LocaleController.getString(R.string.MoGramSecAccount) + " " + e.account
            val body = TextView(context)
            body.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            body.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText))
            body.text = e.details
            row.addView(head)
            row.addView(body)
            listContainer.addView(row)
            val line = View(context)
            line.setBackgroundColor(Theme.getColor(Theme.key_divider))
            listContainer.addView(line, LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(1f)))
        }
    }

    private fun eventTitle(type: String): String = when (type) {
        MoGramSecurityLog.TYPE_UNLOCK_OK -> LocaleController.getString(R.string.MoGramSecEvUnlockOk)
        MoGramSecurityLog.TYPE_UNLOCK_FAIL -> LocaleController.getString(R.string.MoGramSecEvUnlockFail)
        MoGramSecurityLog.TYPE_PIN_SET -> LocaleController.getString(R.string.MoGramSecEvPinSet)
        MoGramSecurityLog.TYPE_PIN_CHANGED -> LocaleController.getString(R.string.MoGramSecEvPinChanged)
        MoGramSecurityLog.TYPE_CHAT_HIDDEN -> LocaleController.getString(R.string.MoGramSecEvChatHidden)
        MoGramSecurityLog.TYPE_CHAT_UNHIDDEN -> LocaleController.getString(R.string.MoGramSecEvChatUnhidden)
        MoGramSecurityLog.TYPE_CHAT_LOCKED -> LocaleController.getString(R.string.MoGramSecEvChatLocked)
        MoGramSecurityLog.TYPE_CHAT_UNLOCKED -> LocaleController.getString(R.string.MoGramSecEvChatUnlocked)
        MoGramSecurityLog.TYPE_SECRET_REVEALED -> LocaleController.getString(R.string.MoGramSecEvRevealed)
        MoGramSecurityLog.TYPE_SECRET_CONCEALED -> LocaleController.getString(R.string.MoGramSecEvConcealed)
        MoGramSecurityLog.TYPE_NEW_SESSION -> LocaleController.getString(R.string.MoGramSecEvNewSession)
        MoGramSecurityLog.TYPE_SESSION_KILLED -> LocaleController.getString(R.string.MoGramSecEvSessionKilled)
        MoGramSecurityLog.TYPE_SESSIONS_RESET -> LocaleController.getString(R.string.MoGramSecEvSessionsReset)
        MoGramSecurityLog.TYPE_PROTECTION_ON -> LocaleController.getString(R.string.MoGramSecEvProtectionOn)
        MoGramSecurityLog.TYPE_PROTECTION_OFF -> LocaleController.getString(R.string.MoGramSecEvProtectionOff)
        MoGramSecurityLog.TYPE_LOG_CLEARED -> LocaleController.getString(R.string.MoGramSecEvLogCleared)
        MoGramSecurityLog.TYPE_TAMPER -> LocaleController.getString(R.string.MoGramSecEvTamper)
        else -> type
    }

    private fun verifyChain() {
        val ok = MoGramSecurityLog.verifyChain()
        parentActivity?.let {
            BulletinFactory.of(this).createSimpleBulletin(
                if (ok) R.raw.chats_infotip else R.raw.error,
                LocaleController.getString(if (ok) R.string.MoGramSecurityLogIntegrityOk else R.string.MoGramSecurityLogIntegrityBad)
            ).show()
        }
        if (!ok) {
            MoGramSecurityLog.log(currentAccount, MoGramSecurityLog.TYPE_TAMPER, "Hash chain verification failed on log view")
        }
    }

    private fun exportLog() {
        val f = MoGramSecurityLog.exportFile()
        if (f == null) {
            showNoLogBulletin()
            return
        }
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                parentActivity!!, org.telegram.messenger.ApplicationLoader.getApplicationId() + ".provider", f)
            val intent = Intent(Intent.ACTION_SEND)
            intent.type = "text/plain"
            intent.putExtra(Intent.EXTRA_STREAM, uri)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            parentActivity?.startActivity(Intent.createChooser(intent, LocaleController.getString(R.string.MoGramSecurityLogExport)))
        } catch (t: Throwable) {
            showNoLogBulletin()
        }
    }

    private fun showNoLogBulletin() {
        parentActivity?.let {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, LocaleController.getString(R.string.MoGramSecurityLogEmpty)).show()
        }
    }

    private fun confirmClear() {
        val activity = parentActivity ?: return
        val builder = AlertDialog.Builder(activity)
        builder.setTitle(LocaleController.getString(R.string.MoGramSecurityLogClear))
        builder.setMessage(LocaleController.getString(R.string.MoGramSecurityLogClearConfirm))
        builder.setPositiveButton(LocaleController.getString(R.string.MoGramSecurityLogClear)) { _, _ ->
            MoGramSecurityLog.clear(currentAccount)
            AndroidUtilities.runOnUIThread { reload() }
        }
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null)
        builder.show()
    }
}
