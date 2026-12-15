package com.exteragram.messenger.api

import android.content.Context

internal enum class MoGramApiScope(val preferenceKey: String) {
    ACCOUNT_LIST("scope_account_list"),
    PHONE_NUMBERS("scope_phone_numbers"),
    CHAT_LIST("scope_chat_list"),
    MESSAGE_READ("scope_message_read"),
    PROFILE_NAME("scope_profile_name"),
    PROFILE_BIO("scope_profile_bio"),
    PROFILE_PHOTO("scope_profile_photo"),
    LOCAL_LOGOUT("scope_local_logout")
}

/** Local opt-in and operation permissions, deliberately off by default. */
internal object MoGramApiPreferences {
    private const val PREFS_NAME = "mogram_lite_developer_api_settings"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SERVER_URL = "server_url"
    const val DEFAULT_SERVER_URL = "http://mogram-api.kdns.fr:20276"

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun isScopeEnabled(context: Context, scope: MoGramApiScope): Boolean =
        prefs(context).getBoolean(scope.preferenceKey, false)

    fun setScopeEnabled(context: Context, scope: MoGramApiScope, enabled: Boolean) {
        prefs(context).edit().putBoolean(scope.preferenceKey, enabled).apply()
    }

    fun getServerUrl(context: Context): String =
        prefs(context).getString(KEY_SERVER_URL, DEFAULT_SERVER_URL) ?: DEFAULT_SERVER_URL

    fun setServerUrl(context: Context, url: String) {
        require(isValidServerUrl(url)) { "invalid API server URL" }
        prefs(context).edit().putString(KEY_SERVER_URL, url.trimEnd('/')).apply()
    }

    fun isValidServerUrl(value: String): Boolean = try {
        val uri = android.net.Uri.parse(value.trim())
        (uri.scheme == "https" || uri.scheme == "http") &&
            !uri.host.isNullOrBlank() && uri.userInfo == null &&
            uri.query == null && uri.fragment == null &&
            uri.path.orEmpty().let { it.isEmpty() || it == "/" }
    } catch (_: Throwable) {
        false
    }

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
