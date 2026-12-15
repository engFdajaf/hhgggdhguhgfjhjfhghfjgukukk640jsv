/*
    MoGram PRO — Room database wiring for the exteradb module.
    All Room @Database classes live in :exteradb (the app module has no KSP);
    this wires their context + hooks from ApplicationLoader.onCreate.
*/
package com.exteragram.messenger.utils

import com.exteragram.messenger.api.ApiController
import com.exteragram.messenger.api.db.ExteraDatabase
import org.telegram.messenger.ApplicationLoader

object MoGramDbWiring {

    @JvmStatic
    fun init() {
        val context = ApplicationLoader.applicationContext ?: return
        ExteraDatabase.init(context)
        ExteraDatabase.onDestructiveMigration = {
            try {
                ApiController.resetSyncState()
            } catch (t: Throwable) {
                MoGramCrashGuard.log("MoGramDbWiring.resetSyncState", t)
            }
        }
    }
}
