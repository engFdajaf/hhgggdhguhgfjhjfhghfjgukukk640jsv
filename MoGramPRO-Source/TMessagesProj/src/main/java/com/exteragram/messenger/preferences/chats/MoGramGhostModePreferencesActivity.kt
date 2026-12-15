package com.exteragram.messenger.preferences.chats

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import com.exteragram.messenger.utils.MoGramGhostMode
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.ArrayList

class MoGramGhostModePreferencesActivity : BasePreferencesActivity() {
    private enum class Setting { HIDE_READ, HIDE_CONTENT_READ, HIDE_TYPING, SEND_OFFLINE_STATUS, HIDE_STORY_VIEWS }

    override fun getTitle(): String = getString(R.string.MoGramGhostModeTitle)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asHeader(getString(R.string.MoGramGhostModeTitle)))
        items.add(uCheck(Setting.HIDE_READ, getString(R.string.MoGramGhostHideRead), MoGramGhostMode.hideReadReceipts()))
        items.add(uCheck(Setting.HIDE_CONTENT_READ, getString(R.string.MoGramGhostHideContentRead), MoGramGhostMode.hideContentReadReceipts()))
        items.add(uCheck(Setting.HIDE_TYPING, getString(R.string.MoGramGhostHideTyping), MoGramGhostMode.hideTypingStatus()))
        items.add(uCheck(Setting.SEND_OFFLINE_STATUS, getString(R.string.MoGramGhostOfflineStatus), MoGramGhostMode.sendOfflineStatus()))
        items.add(uCheck(Setting.HIDE_STORY_VIEWS, getString(R.string.MoGramHideStoryViews), MoGramGhostMode.hideStoryViews()))
        items.add(UItem.asShadow(getString(R.string.MoGramHideStoryViewsInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id !in 1..Setting.entries.size) return
        when (Setting.entries[item.id - 1]) {
            Setting.HIDE_READ -> toggleBooleanSettingAndRefresh(item, MoGramGhostMode::setHideReadReceipts)
            Setting.HIDE_CONTENT_READ -> toggleBooleanSettingAndRefresh(item, MoGramGhostMode::setHideContentReadReceipts)
            Setting.HIDE_TYPING -> toggleBooleanSettingAndRefresh(item, MoGramGhostMode::setHideTypingStatus)
            Setting.SEND_OFFLINE_STATUS -> toggleBooleanSettingAndRefresh(item, MoGramGhostMode::setSendOfflineStatus)
            Setting.HIDE_STORY_VIEWS -> toggleBooleanSettingAndRefresh(item, MoGramGhostMode::setHideStoryViews)
        }
    }
}
