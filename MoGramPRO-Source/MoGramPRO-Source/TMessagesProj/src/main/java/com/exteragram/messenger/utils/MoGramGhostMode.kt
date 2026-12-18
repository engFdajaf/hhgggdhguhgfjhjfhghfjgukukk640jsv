package com.exteragram.messenger.utils

import org.telegram.messenger.MessagesController
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_account

/**
 * Device-local Ghost Mode controls. This does not guarantee invisibility: another
 * active session or other Telegram actions can still update server-side activity.
 */
object MoGramGhostMode {
    private const val KEY_HIDE_STORY_VIEWS = "hideStoryViews"
    private const val KEY_HIDE_READ = "mogram_ghost_hide_read"
    private const val KEY_HIDE_CONTENT_READ = "mogram_ghost_hide_content_read"
    private const val KEY_HIDE_TYPING = "mogram_ghost_hide_typing"
    private const val KEY_SEND_OFFLINE_STATUS = "mogram_ghost_send_offline_status"

    private fun preferences() = MessagesController.getGlobalMainSettings()

    @JvmStatic fun hideReadReceipts(): Boolean = preferences().getBoolean(KEY_HIDE_READ, false)
    @JvmStatic fun setHideReadReceipts(value: Boolean) { preferences().edit().putBoolean(KEY_HIDE_READ, value).apply() }

    @JvmStatic fun hideContentReadReceipts(): Boolean = preferences().getBoolean(KEY_HIDE_CONTENT_READ, false)
    @JvmStatic fun setHideContentReadReceipts(value: Boolean) { preferences().edit().putBoolean(KEY_HIDE_CONTENT_READ, value).apply() }

    @JvmStatic fun hideTypingStatus(): Boolean = preferences().getBoolean(KEY_HIDE_TYPING, false)
    @JvmStatic fun setHideTypingStatus(value: Boolean) { preferences().edit().putBoolean(KEY_HIDE_TYPING, value).apply() }

    @JvmStatic fun sendOfflineStatus(): Boolean = preferences().getBoolean(KEY_SEND_OFFLINE_STATUS, false)
    @JvmStatic fun setSendOfflineStatus(value: Boolean) { preferences().edit().putBoolean(KEY_SEND_OFFLINE_STATUS, value).apply() }

    /** AyuGram "Hide story views": stories are marked read locally but stories.readStories is never sent. */
    @JvmStatic fun hideStoryViews(): Boolean = preferences().getBoolean(KEY_HIDE_STORY_VIEWS, false)
    @JvmStatic fun setHideStoryViews(value: Boolean) { preferences().edit().putBoolean(KEY_HIDE_STORY_VIEWS, value).apply() }

    /** Rewrite the existing status request; no new request is generated. */
    @JvmStatic
    fun prepareRequest(request: TLObject) {
        if (sendOfflineStatus() && request is TL_account.updateStatus) {
            request.offline = true
        }
    }

    /** Returns a correctly typed local success response when this request is suppressed. */
    @JvmStatic
    fun localResponseFor(request: TLObject): TLObject? {
        if (hideReadReceipts() && request is TLRPC.TL_messages_readHistory) {
            return TLRPC.TL_messages_affectedMessages().apply {
                pts = -1
                pts_count = 0
            }
        }
        if (hideReadReceipts() && (request is TLRPC.TL_channels_readHistory ||
                    request is TLRPC.TL_messages_readEncryptedHistory)) {
            return TLRPC.TL_boolTrue()
        }
        if (hideContentReadReceipts() && request is TLRPC.TL_messages_readMessageContents) {
            return TLRPC.TL_messages_affectedMessages().apply {
                pts = -1
                pts_count = 0
            }
        }
        if (hideContentReadReceipts() && request is TLRPC.TL_channels_readMessageContents) {
            return TLRPC.TL_boolTrue()
        }
        if (hideTypingStatus() && (request is TLRPC.TL_messages_setTyping ||
                    request is TLRPC.TL_messages_setEncryptedTyping)) {
            return TLRPC.TL_boolTrue()
        }
        return null
    }
}
