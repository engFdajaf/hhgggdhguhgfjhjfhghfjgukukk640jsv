/*
 * Local message filtering inspired by AyuGram's documented filter feature.
 * Rules stay in app-private preferences and are never synchronized or uploaded.
 */
package com.exteragram.messenger.utils.chats

import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import java.util.regex.Pattern

object AyuMessageFilters {
    private const val KEY_ENABLED = "ayu_message_filters_enabled"
    private const val KEY_CASE_INSENSITIVE = "ayu_message_filters_case_insensitive"
    private const val KEY_HIDE_SPONSORED = "ayu_message_filters_hide_sponsored"
    private const val KEY_RULES = "ayu_message_filters_rules"
    private const val MAX_RULES = 50
    private val lock = Any()

    @Volatile private var cachedSource: List<String>? = null
    @Volatile private var cachedCaseInsensitive: Boolean? = null
    @Volatile private var cachedPatterns: List<Pattern> = emptyList()

    private fun preferences() = MessagesController.getGlobalMainSettings()

    @JvmStatic
    fun isEnabled(): Boolean = preferences().getBoolean(KEY_ENABLED, false)

    @JvmStatic
    fun setEnabled(enabled: Boolean) {
        preferences().edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    @JvmStatic
    fun isCaseInsensitive(): Boolean = preferences().getBoolean(KEY_CASE_INSENSITIVE, true)

    @JvmStatic
    fun setCaseInsensitive(enabled: Boolean) {
        preferences().edit().putBoolean(KEY_CASE_INSENSITIVE, enabled).apply()
        synchronized(lock) { cachedSource = null }
    }

    @JvmStatic
    fun hideSponsoredMessages(): Boolean = preferences().getBoolean(KEY_HIDE_SPONSORED, false)

    @JvmStatic
    fun setHideSponsoredMessages(enabled: Boolean) {
        preferences().edit().putBoolean(KEY_HIDE_SPONSORED, enabled).apply()
    }

    @JvmStatic
    fun rules(): List<String> = readRules()

    @JvmStatic
    fun addRule(rule: String): Boolean {
        val trimmed = rule.trim()
        if (trimmed.isEmpty() || runCatching { Pattern.compile(trimmed, flags()) }.isFailure) return false
        val current = readRules().toMutableList()
        if (trimmed in current || current.size >= MAX_RULES) return false
        current.add(trimmed)
        writeRules(current)
        return true
    }

    @JvmStatic
    fun replaceRule(index: Int, rule: String): Boolean {
        val trimmed = rule.trim()
        if (trimmed.isEmpty() || runCatching { Pattern.compile(trimmed, flags()) }.isFailure) return false
        val current = readRules().toMutableList()
        if (index !in current.indices || current.indices.any { it != index && current[it] == trimmed }) return false
        current[index] = trimmed
        writeRules(current)
        return true
    }

    @JvmStatic
    fun removeRule(index: Int): Boolean {
        val current = readRules().toMutableList()
        if (index !in current.indices) return false
        current.removeAt(index)
        writeRules(current)
        return true
    }

    @JvmStatic
    fun isFiltered(account: Int, message: MessageObject?): Boolean {
        if (message?.messageOwner == null) return false
        if (hideSponsoredMessages() && message.isSponsored()) return true
        if (!isEnabled()) return false
        val patterns = compiledPatterns()
        if (patterns.isEmpty()) return false
        val text = runCatching {
            ChatUtils.getInstance(account).getMessageText(message, null)?.toString()
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return false
        return patterns.any { pattern -> runCatching { pattern.matcher(text).find() }.getOrDefault(false) }
    }

    private fun flags(): Int = if (isCaseInsensitive()) Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE else 0

    private fun readRules(): List<String> = preferences().getString(KEY_RULES, "")
        .orEmpty()
        .split('\n')
        .map(String::trim)
        .filter(String::isNotEmpty)
        .take(MAX_RULES)

    private fun writeRules(rules: List<String>) {
        preferences().edit().putString(KEY_RULES, rules.take(MAX_RULES).joinToString("\n")).apply()
        synchronized(lock) { cachedSource = null }
    }

    private fun compiledPatterns(): List<Pattern> {
        val source = readRules()
        val insensitive = isCaseInsensitive()
        if (cachedSource == source && cachedCaseInsensitive == insensitive) return cachedPatterns
        synchronized(lock) {
            if (cachedSource != source || cachedCaseInsensitive != insensitive) {
                val patternFlags = if (insensitive) Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE else 0
                cachedPatterns = source.mapNotNull { runCatching { Pattern.compile(it, patternFlags) }.getOrNull() }
                cachedSource = source
                cachedCaseInsensitive = insensitive
            }
            return cachedPatterns
        }
    }
}
