package com.exteragram.messenger.preferences.chats

import android.app.AlertDialog
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.Toast
import com.exteragram.messenger.preferences.BasePreferencesActivity
import com.exteragram.messenger.utils.chats.AyuMessageFilters
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.ArrayList

class AyuMessageFiltersPreferencesActivity : BasePreferencesActivity() {
    private enum class Setting { ENABLED, CASE_INSENSITIVE, HIDE_SPONSORED }

    override fun getTitle(): String = getString(R.string.AyuMessageFiltersTitle)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asHeader(getString(R.string.AyuMessageFiltersTitle)))
        items.add(uCheck(Setting.ENABLED, getString(R.string.AyuMessageFiltersEnabled), AyuMessageFilters.isEnabled()))
        items.add(uCheck(Setting.CASE_INSENSITIVE, getString(R.string.AyuMessageFiltersIgnoreCase), AyuMessageFilters.isCaseInsensitive()))
        items.add(uCheck(Setting.HIDE_SPONSORED, getString(R.string.AyuHideSponsoredMessages), AyuMessageFilters.hideSponsoredMessages()))
        items.add(UItem.asShadow(getString(R.string.AyuMessageFiltersInfo)))

        items.add(UItem.asHeader(getString(R.string.AyuMessageFilterRules)))
        items.add(uButton(100, getString(R.string.AyuMessageFilterAdd), accent = true))
        AyuMessageFilters.rules().forEachIndexed { index, rule ->
            items.add(uButton(1000 + index, rule, value = getString(R.string.AyuMessageFilterEditHint)))
        }
        items.add(UItem.asShadow(getString(R.string.AyuMessageFilterRuleInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id in 1..Setting.entries.size -> when (Setting.entries[item.id - 1]) {
                Setting.ENABLED -> {
                    toggleBooleanSettingAndRefresh(item) { AyuMessageFilters.setEnabled(it) }
                    parentLayout.rebuildFragments(0)
                }
                Setting.CASE_INSENSITIVE -> {
                    toggleBooleanSettingAndRefresh(item) { AyuMessageFilters.setCaseInsensitive(it) }
                    parentLayout.rebuildFragments(0)
                }
                Setting.HIDE_SPONSORED -> {
                    toggleBooleanSettingAndRefresh(item) { AyuMessageFilters.setHideSponsoredMessages(it) }
                    parentLayout.rebuildFragments(0)
                }
            }
            item.id == 100 -> showRuleEditor(null)
            item.id >= 1000 -> showRuleEditor(item.id - 1000)
        }
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        val index = item.id - 1000
        if (index !in AyuMessageFilters.rules().indices) return super.onLongClick(item, view, position, x, y)
        AlertDialog.Builder(context)
            .setTitle(R.string.AyuMessageFilterDeleteTitle)
            .setMessage(R.string.AyuMessageFilterDeleteInfo)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.Delete) { _, _ ->
                AyuMessageFilters.removeRule(index)
                listView.adapter?.update(true)
                parentLayout.rebuildFragments(0)
            }
            .show()
        return true
    }

    private fun showRuleEditor(index: Int?) {
        val rules = AyuMessageFilters.rules()
        if (index != null && index !in rules.indices) return
        val input = EditText(context).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            hint = getString(R.string.AyuMessageFilterRegexHint)
            setText(index?.let(rules::get).orEmpty())
            setSelection(text.length)
            val padding = AndroidUtilities.dp(20f)
            setPadding(padding, padding, padding, padding)
        }
        AlertDialog.Builder(context)
            .setTitle(if (index == null) R.string.AyuMessageFilterAdd else R.string.AyuMessageFilterEdit)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val result = if (index == null) AyuMessageFilters.addRule(input.text.toString())
                else AyuMessageFilters.replaceRule(index, input.text.toString())
                if (!result) {
                    Toast.makeText(context, getString(R.string.AyuMessageFilterInvalid), Toast.LENGTH_SHORT).show()
                } else {
                    parentLayout.rebuildFragments(0)
                }
                listView.adapter?.update(true)
            }
            .show()
    }
}
