package com.exteragram.messenger.plugins.catalog.db

import android.content.Context

object MoGramDbContextHolder {
    @Volatile
    var appContext: Context? = null
        private set

    @JvmStatic
    fun set(context: Context?) {
        appContext = context
    }
}
