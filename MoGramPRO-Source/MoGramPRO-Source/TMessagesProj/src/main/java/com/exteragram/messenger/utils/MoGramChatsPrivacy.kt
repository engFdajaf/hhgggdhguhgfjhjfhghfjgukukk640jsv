package com.exteragram.messenger.utils

import android.content.Context
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * MoGram PRO chats privacy: Hidden Chats (iMe style) + per-chat lock (iMe/Plus style).
 *
 * Hidden chats disappear from the dialogs list, search and notifications and are
 * reachable only through the secret entry (long-press on the compose FAB) guarded
 * by PIN / biometrics. Per-chat lock covers every way a chat can be opened with a
 * full-screen gate and optionally hides its content in notifications.
 */
object MoGramChatsPrivacy {

    private const val KEY_HIDDEN = "hidden_dialogs"
    private const val KEY_LOCKED = "locked_dialogs"
    private const val KEY_PIN_HASH = "pin_hash"
    private const val KEY_PIN_SALT = "pin_salt"
    private const val KEY_BIOMETRIC = "biometric_enabled"
    private const val KEY_FAIL_COUNT = "failed_unlock_count"
    private const val KEY_HIDE_LOCKED_NOTIFICATION_CONTENT = "hide_locked_notification_content"

    private val syncRoot = Any()
    private val revealedAccounts = HashSet<Int>()
    private val unlockedDialogs = HashSet<String>()

    private fun prefs(account: Int) =
        ApplicationLoader.applicationContext.getSharedPreferences("mogram_chats_privacy_$account", Context.MODE_PRIVATE)

    // --- Hidden chats ---

    @JvmStatic
    fun hiddenDialogs(account: Int): Set<Long> {
        val raw = prefs(account).getStringSet(KEY_HIDDEN, null) ?: return emptySet()
        val out = HashSet<Long>()
        for (s in raw) {
            try { out.add(s.toLong()) } catch (_: NumberFormatException) {}
        }
        return out
    }

    @JvmStatic
    fun isHidden(account: Int, dialogId: Long): Boolean {
        if (dialogId == 0L) return false
        if (isRevealed(account)) return false
        return prefs(account).getStringSet(KEY_HIDDEN, null)?.contains(dialogId.toString()) == true
    }

    @JvmStatic
    fun setHidden(account: Int, dialogId: Long, hidden: Boolean) {
        synchronized(syncRoot) {
            val set = HashSet(prefs(account).getStringSet(KEY_HIDDEN, HashSet()))
            if (hidden) set.add(dialogId.toString()) else set.remove(dialogId.toString())
            prefs(account).edit().putStringSet(KEY_HIDDEN, set).apply()
        }
        MoGramSecurityLog.log(account,
            if (hidden) MoGramSecurityLog.TYPE_CHAT_HIDDEN else MoGramSecurityLog.TYPE_CHAT_UNHIDDEN,
            "dialog=" + dialogId)
    }

    @JvmStatic
    fun hasHiddenDialogs(account: Int): Boolean =
        !prefs(account).getStringSet(KEY_HIDDEN, null).isNullOrEmpty()

    @JvmStatic
    fun hiddenDialogsCount(account: Int): Int =
        prefs(account).getStringSet(KEY_HIDDEN, null)?.size ?: 0

    /** Whether hidden chats are temporarily visible (after secret entry). */
    @JvmStatic
    fun isRevealed(account: Int): Boolean = synchronized(syncRoot) { revealedAccounts.contains(account) }

    @JvmStatic
    fun setRevealed(account: Int, revealed: Boolean) {
        synchronized(syncRoot) {
            if (revealed) revealedAccounts.add(account) else revealedAccounts.remove(account)
        }
    }

    // --- Per-chat lock ---

    @JvmStatic
    fun lockedDialogs(account: Int): Set<Long> {
        val raw = prefs(account).getStringSet(KEY_LOCKED, null) ?: return emptySet()
        val out = HashSet<Long>()
        for (s in raw) {
            try { out.add(s.toLong()) } catch (_: NumberFormatException) {}
        }
        return out
    }

    @JvmStatic
    fun isLocked(account: Int, dialogId: Long): Boolean {
        if (dialogId == 0L) return false
        return prefs(account).getStringSet(KEY_LOCKED, null)?.contains(dialogId.toString()) == true
    }

    @JvmStatic
    fun setLocked(account: Int, dialogId: Long, locked: Boolean) {
        synchronized(syncRoot) {
            val set = HashSet(prefs(account).getStringSet(KEY_LOCKED, HashSet()))
            if (locked) set.add(dialogId.toString()) else set.remove(dialogId.toString())
            prefs(account).edit().putStringSet(KEY_LOCKED, set).apply()
        }
        MoGramSecurityLog.log(account,
            if (locked) MoGramSecurityLog.TYPE_CHAT_LOCKED else MoGramSecurityLog.TYPE_CHAT_UNLOCKED,
            "dialog=" + dialogId)
    }

    @JvmStatic
    fun isUnlocked(account: Int, dialogId: Long): Boolean =
        synchronized(syncRoot) { unlockedDialogs.contains("$account:$dialogId") }

    @JvmStatic
    fun unlockDialog(account: Int, dialogId: Long) {
        synchronized(syncRoot) { unlockedDialogs.add("$account:$dialogId") }
    }

    @JvmStatic
    fun relockDialog(account: Int, dialogId: Long) {
        synchronized(syncRoot) { unlockedDialogs.remove("$account:$dialogId") }
    }

    @JvmStatic
    fun isLockedAndNotUnlocked(account: Int, dialogId: Long): Boolean =
        isLocked(account, dialogId) && !isUnlocked(account, dialogId)

    // --- PIN ---

    @JvmStatic
    fun isPinSet(account: Int): Boolean =
        !prefs(account).getString(KEY_PIN_HASH, null).isNullOrEmpty()

    @JvmStatic
    fun setPin(account: Int, pin: String) {
        val hadPin = isPinSet(account)
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        prefs(account).edit()
            .putString(KEY_PIN_SALT, toHex(salt))
            .putString(KEY_PIN_HASH, toHex(hash(salt, pin)))
            .apply()
        MoGramSecurityLog.log(account,
            if (hadPin) MoGramSecurityLog.TYPE_PIN_CHANGED else MoGramSecurityLog.TYPE_PIN_SET,
            "PIN " + if (hadPin) "changed" else "set")
    }

    @JvmStatic
    fun checkPin(account: Int, pin: String): Boolean {
        val saltHex = prefs(account).getString(KEY_PIN_SALT, null) ?: return false
        val hashHex = prefs(account).getString(KEY_PIN_HASH, null) ?: return false
        return MessageDigest.isEqual(hashHex.toByteArray(), toHex(hash(fromHex(saltHex), pin)).toByteArray())
    }

    // --- Biometrics ---

    @JvmStatic
    fun biometricEnabled(account: Int): Boolean =
        prefs(account).getBoolean(KEY_BIOMETRIC, false)

    @JvmStatic
    fun setBiometricEnabled(account: Int, enabled: Boolean) {
        prefs(account).edit().putBoolean(KEY_BIOMETRIC, enabled).apply()
    }

    @JvmStatic
    fun anyProtectionConfigured(account: Int): Boolean =
        isPinSet(account) || biometricEnabled(account)

    // --- Notifications ---

    @JvmStatic
    fun hideLockedNotificationContent(account: Int): Boolean =
        prefs(account).getBoolean(KEY_HIDE_LOCKED_NOTIFICATION_CONTENT, true)

    @JvmStatic
    fun setHideLockedNotificationContent(account: Int, value: Boolean) {
        prefs(account).edit().putBoolean(KEY_HIDE_LOCKED_NOTIFICATION_CONTENT, value).apply()
    }

    /** Should a new message in this dialog produce no notification at all. */
    @JvmStatic
    fun isNotificationSuppressed(account: Int, dialogId: Long): Boolean {
        if (dialogId == 0L) return false
        if (isHidden(account, dialogId)) return true
        return isLocked(account, dialogId) && hideLockedNotificationContent(account)
    }

    // --- DialogsActivity list filtering ---

    @JvmStatic
    fun filterHiddenDialogs(account: Int, array: java.util.ArrayList<org.telegram.tgnet.TLRPC.Dialog>): java.util.ArrayList<org.telegram.tgnet.TLRPC.Dialog> {
        val hidden = prefs(account).getStringSet(KEY_HIDDEN, null)
        if (hidden == null || hidden.isEmpty() || isRevealed(account)) {
            return array
        }
        val out = java.util.ArrayList<org.telegram.tgnet.TLRPC.Dialog>(array.size)
        for (dialog in array) {
            if (dialog != null && !hidden.contains(dialog.id.toString())) {
                out.add(dialog)
            }
        }
        return out
    }

    /** True while hidden chats should be filtered out of search results. */
    @JvmStatic
    fun isSearchFilteringActive(account: Int): Boolean =
        !isRevealed(account) && hasHiddenDialogs(account)

    // --- ChatActivity lock overlay ---

    /**
     * Full-screen opaque gate for locked chats. Covers the entire chat view until
     * PIN/biometric access is granted. Used by ChatActivity for every open path.
     */
    @JvmStatic
    fun attachLockOverlay(fragment: BaseFragment, parent: android.view.ViewGroup, onUnlocked: Runnable): android.view.View {
        val context = parent.context
        val account = fragment.currentAccount
        val dialogId = (fragment as? org.telegram.ui.ChatActivity)?.dialogId ?: 0L

        val overlay = android.widget.FrameLayout(context)
        overlay.isClickable = true
        overlay.isFocusable = true
        overlay.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, fragment.resourceProvider))

        val column = android.widget.LinearLayout(context)
        column.orientation = android.widget.LinearLayout.VERTICAL
        column.gravity = android.view.Gravity.CENTER

        val icon = android.widget.ImageView(context)
        icon.setImageResource(R.drawable.fingerprint)
        icon.setColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, fragment.resourceProvider))
        column.addView(icon, android.widget.LinearLayout.LayoutParams(AndroidUtilities.dp(56f), AndroidUtilities.dp(56f)))

        val title = android.widget.TextView(context)
        title.text = LocaleController.getString(R.string.MoGramChatLockedTitle)
        title.setTextSize(20f)
        title.setTypeface(AndroidUtilities.bold())
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, fragment.resourceProvider))
        title.gravity = android.view.Gravity.CENTER
        val titleParams = android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
        titleParams.topMargin = AndroidUtilities.dp(16f)
        column.addView(title, titleParams)

        val subtitle = android.widget.TextView(context)
        subtitle.text = LocaleController.getString(R.string.MoGramChatLockedDesc)
        subtitle.setTextSize(15f)
        subtitle.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, fragment.resourceProvider))
        subtitle.gravity = android.view.Gravity.CENTER
        val subtitleParams = android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
        subtitleParams.topMargin = AndroidUtilities.dp(6f)
        column.addView(subtitle, subtitleParams)

        val button = android.widget.TextView(context)
        button.text = LocaleController.getString(R.string.MoGramChatsPrivacyUnlock)
        button.setTextSize(16f)
        button.setTypeface(AndroidUtilities.bold())
        button.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, fragment.resourceProvider))
        button.gravity = android.view.Gravity.CENTER
        val buttonParams = android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            AndroidUtilities.dp(48f)
        )
        buttonParams.topMargin = AndroidUtilities.dp(24f)
        column.addView(button, buttonParams)

        overlay.addView(
            column,
            android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER
            )
        )
        parent.addView(
            overlay,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT
        )

        fun attemptUnlock() {
            requestAccess(fragment) {
                AndroidUtilities.runOnUIThread {
                    unlockDialog(account, dialogId)
                    overlay.animate().alpha(0f).setDuration(180L).withEndAction {
                        parent.removeView(overlay)
                        onUnlocked.run()
                    }.start()
                }
            }
        }
        button.setOnClickListener { attemptUnlock() }
        overlay.post { attemptUnlock() }
        return overlay
    }

    // --- Secret entry + guard dialogs ---

    /**
     * Secret entry: long-press on the compose FAB. Reveals hidden chats after
     * PIN/biometric check, or hides them again if already revealed.
     */
    @JvmStatic
    fun onSecretEntryTapped(fragment: BaseFragment) {
        val account = fragment.currentAccount
        if (!hasHiddenDialogs(account)) {
            showBulletin(fragment, LocaleController.getString(R.string.MoGramHiddenChatsNone))
            return
        }
        if (isRevealed(account)) {
            setRevealed(account, false)
            MoGramSecurityLog.log(account, MoGramSecurityLog.TYPE_SECRET_CONCEALED, "hidden chats concealed again via secret entry")
            refreshDialogsList(fragment)
            showBulletin(fragment, LocaleController.getString(R.string.MoGramHiddenChatsHiddenAgain))
            return
        }
        requestAccess(fragment) {
            setRevealed(account, true)
            prefs(account).edit().putInt(KEY_FAIL_COUNT, 0).apply()
            MoGramSecurityLog.log(account, MoGramSecurityLog.TYPE_SECRET_REVEALED, "hidden chats revealed via secret entry (${hiddenDialogsCount(account)} chats)")
            refreshDialogsList(fragment)
            showBulletin(fragment, LocaleController.getString(R.string.MoGramHiddenChatsRevealed))
        }
    }

    /**
     * Requests access with biometrics when configured, falling back to PIN.
     * [onSuccess] runs on the UI thread.
     */
    @JvmStatic
    fun requestAccess(fragment: BaseFragment, onSuccess: Runnable) {
        val activity = fragment.parentActivity ?: return onSuccess.run()
        if (!isPinSet(fragment.currentAccount)) {
            if (biometricEnabled(fragment.currentAccount) && BiometricHelper.canUseBiometrics(activity)) {
                BiometricHelper.authenticate(activity) { ok -> if (ok) onSuccess.run() }
            } else {
                onSuccess.run()
            }
            return
        }
        if (biometricEnabled(fragment.currentAccount) && BiometricHelper.canUseBiometrics(activity)) {
            BiometricHelper.authenticate(activity) { ok ->
                if (ok) {
                    MoGramSecurityLog.log(fragment.currentAccount, MoGramSecurityLog.TYPE_UNLOCK_OK, "method=biometric")
                    onSuccess.run()
                } else {
                    val fails = prefs(fragment.currentAccount).getInt(KEY_FAIL_COUNT, 0) + 1
                    prefs(fragment.currentAccount).edit().putInt(KEY_FAIL_COUNT, fails).apply()
                    MoGramSecurityLog.log(fragment.currentAccount, MoGramSecurityLog.TYPE_UNLOCK_FAIL, "method=biometric rejected (consecutive failures: $fails)")
                    AndroidUtilities.runOnUIThread { showPinDialog(fragment, onSuccess) }
                }
            }
        } else {
            showPinDialog(fragment, onSuccess)
        }
    }

    private fun showPinDialog(fragment: BaseFragment, onSuccess: Runnable) {
        val activity = fragment.parentActivity ?: return onSuccess.run()
        val account = fragment.currentAccount
        val builder = AlertDialog.Builder(activity)
        builder.setTitle(LocaleController.getString(R.string.MoGramChatsPrivacyPin))
        val input = newPinInput(activity, fragment.resourceProvider)
        builder.setView(input.first)
        builder.setPositiveButton(LocaleController.getString(R.string.MoGramChatsPrivacyUnlock)) { _, _ ->
            if (checkPin(account, input.second.text.toString())) {
                MoGramSecurityLog.log(account, MoGramSecurityLog.TYPE_UNLOCK_OK, "method=PIN")
                onSuccess.run()
            } else {
                val fails = prefs(account).getInt(KEY_FAIL_COUNT, 0) + 1
                prefs(account).edit().putInt(KEY_FAIL_COUNT, fails).apply()
                MoGramSecurityLog.log(account, MoGramSecurityLog.TYPE_UNLOCK_FAIL, "method=PIN wrong code (consecutive failures: $fails)")
                showBulletin(fragment, LocaleController.getString(R.string.MoGramChatsPrivacyWrongPin))
            }
        }
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null)
        builder.show()
    }

    /** Shown when the user tries to lock a chat without any protection configured. */
    @JvmStatic
    fun showSetupNotice(fragment: BaseFragment) {
        val activity = fragment.parentActivity ?: return
        val builder = AlertDialog.Builder(activity)
        builder.setTitle(LocaleController.getString(R.string.MoGramChatsPrivacyTitle))
        builder.setMessage(LocaleController.getString(R.string.MoGramChatsPrivacySetupNotice))
        builder.setPositiveButton(LocaleController.getString(R.string.MoGramChatsPrivacySetPin)) { _, _ ->
            showPinSetupDialog(fragment, null)
        }
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null)
        builder.show()
    }

    /** Two-step PIN setup (enter + confirm). */
    @JvmStatic
    fun showPinSetupDialog(fragment: BaseFragment, onDone: Runnable?) {
        val activity = fragment.parentActivity ?: return
        val account = fragment.currentAccount
        val first = newPinInput(activity, fragment.resourceProvider)
        val builder = AlertDialog.Builder(activity)
        builder.setTitle(LocaleController.getString(R.string.MoGramChatsPrivacySetPin))
        builder.setView(first.first)
        builder.setPositiveButton(LocaleController.getString(R.string.Continue)) { _, _ ->
            val pin = first.second.text.toString()
            if (pin.length < 4) {
                showBulletin(fragment, LocaleController.getString(R.string.MoGramChatsPrivacyPinTooShort))
                return@setPositiveButton
            }
            val second = newPinInput(activity, fragment.resourceProvider)
            val builder2 = AlertDialog.Builder(activity)
            builder2.setTitle(LocaleController.getString(R.string.MoGramChatsPrivacyConfirmPin))
            builder2.setView(second.first)
            builder2.setPositiveButton(LocaleController.getString(R.string.Done)) { _, _ ->
                if (second.second.text.toString() == pin) {
                    setPin(account, pin)
                    showBulletin(fragment, LocaleController.getString(R.string.MoGramChatsPrivacyPinSet))
                    onDone?.run()
                } else {
                    showBulletin(fragment, LocaleController.getString(R.string.MoGramChatsPrivacyPinMismatch))
                }
            }
            builder2.setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            builder2.show()
        }
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null)
        builder.show()
    }

    @JvmStatic
    fun newPinInput(
        context: android.content.Context,
        resourcesProvider: Theme.ResourcesProvider?
    ): Pair<android.view.View, android.widget.EditText> {
        val editText = org.telegram.ui.Components.EditTextBoldCursor(context)
        editText.setTextSize(18f)
        editText.setInputType(android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider))
        editText.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider))
        editText.setHint(LocaleController.getString(R.string.MoGramChatsPrivacyPinHint))
        editText.requestFocus()
        val container = android.widget.FrameLayout(context)
        val pad = AndroidUtilities.dp(24f)
        container.setPadding(pad, AndroidUtilities.dp(12f), pad, 0)
        container.addView(
            editText,
            android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        return Pair(container, editText)
    }

    @JvmStatic
    fun showBulletin(fragment: BaseFragment, text: String) {
        try {
            org.telegram.ui.Components.BulletinFactory.of(fragment)
                .createSimpleBulletin(R.drawable.ic_lock_header, text)
                .show()
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    @JvmStatic
    fun refreshDialogsList(fragment: BaseFragment) {
        AndroidUtilities.runOnUIThread {
            try {
                val dialogsActivity = fragment as? org.telegram.ui.DialogsActivity ?: return@runOnUIThread
                dialogsActivity.moGramNotifyDialogsChanged()
            } catch (e: Throwable) {
                FileLog.e(e)
            }
        }
    }

    // --- helpers ---

    private fun hash(salt: ByteArray, pin: String): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        digest.update(pin.toByteArray(Charsets.UTF_8))
        return digest.digest()
    }

    private fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(Character.forDigit((b.toInt() shr 4) and 0xF, 16))
            sb.append(Character.forDigit(b.toInt() and 0xF, 16))
        }
        return sb.toString()
    }

    private fun fromHex(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = ((Character.digit(hex[i * 2], 16) shl 4) or Character.digit(hex[i * 2 + 1], 16)).toByte()
        }
        return out
    }

    /** Biometric prompt helper bound to the (FragmentActivity) parent activity. */
    object BiometricHelper {

        @JvmStatic
        fun canUseBiometrics(activity: android.app.Activity?): Boolean {
            if (activity == null) return false
            return try {
                val manager = androidx.biometric.BiometricManager.from(activity)
                manager.canAuthenticate(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                        androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS
            } catch (e: Throwable) {
                false
            }
        }

        @JvmStatic
        fun authenticate(activity: android.app.Activity, onResult: (Boolean) -> Unit) {
            try {
                val fragmentActivity = activity as? androidx.fragment.app.FragmentActivity
                    ?: return onResult(false)
                val executor = androidx.core.content.ContextCompat.getMainExecutor(fragmentActivity)
                val prompt = androidx.biometric.BiometricPrompt(
                    fragmentActivity,
                    executor,
                    object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: androidx.biometric.BiometricPrompt.AuthenticationResult) {
                            onResult(true)
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            onResult(false)
                        }
                    }
                )
                val info = androidx.biometric.BiometricPrompt.PromptInfo.Builder()
                    .setTitle(LocaleController.getString(R.string.MoGramChatsPrivacyBiometricTitle))
                    .setSubtitle(LocaleController.getString(R.string.MoGramChatsPrivacyBiometricSubtitle))
                    .setAllowedAuthenticators(
                        androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                                androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                    .build()
                prompt.authenticate(info)
            } catch (e: Throwable) {
                FileLog.e(e)
                onResult(false)
            }
        }
    }
}
