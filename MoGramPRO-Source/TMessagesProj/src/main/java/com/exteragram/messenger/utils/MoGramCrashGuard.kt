package com.exteragram.messenger.utils

import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import java.io.File

/**
 * MoGram PRO crash guard: records uncaught per-fragment errors to a file the user
 * can share (mogram_crash_guard.txt) so crashes in rarely-hit code paths can be
 * diagnosed without logcat.
 */
object MoGramCrashGuard {
    private const val FILE_NAME = "mogram_crash_guard.txt"
    private const val MAX_SIZE = 256 * 1024

    /** Log a plain diagnostic message (no throwable) to mogram_crash_guard.txt. */
    @JvmStatic
    fun logMsg(where: String, message: String) {
        try {
            val dir = ApplicationLoader.applicationContext.filesDir
            val file = File(dir, FILE_NAME)
            val sb = StringBuilder()
            sb.append("== ").append(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(System.currentTimeMillis()))
                .append(" | ").append(where).append(" | ").append(message).append('\n')
            org.telegram.messenger.Utilities.globalQueue.postRunnable {
                try {
                    var text = if (file.exists() && file.length() > MAX_SIZE) "" else if (file.exists()) file.readText() else ""
                    text = sb.toString() + text
                    if (text.length > MAX_SIZE) text = text.substring(0, MAX_SIZE)
                    file.writeText(text)
                } catch (e: Exception) {
                    FileLog.e(e)
                }
            }
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    @JvmStatic
    fun log(where: String, t: Throwable?) {
        try {
            FileLog.e(t)
            val dir = ApplicationLoader.applicationContext.filesDir
            val file = File(dir, FILE_NAME)
            val sb = StringBuilder()
            sb.append("== ").append(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(System.currentTimeMillis()))
                .append(" | ").append(where).append('\n')
            sb.append(t?.toString() ?: "null").append('\n')
            t?.stackTrace?.take(40)?.forEach { sb.append("  at ").append(it).append('\n') }
            sb.append('\n')
            org.telegram.messenger.Utilities.globalQueue.postRunnable {
                try {
                    var text = if (file.exists() && file.length() > MAX_SIZE) "" else if (file.exists()) file.readText() else ""
                    text = sb.toString() + text
                    if (text.length > MAX_SIZE) text = text.substring(0, MAX_SIZE)
                    file.writeText(text)
                } catch (e: Exception) {
                    FileLog.e(e)
                }
            }
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    /**
     * MoGram PRO never-drop connection system for bot accounts.
     *
     * Root causes of drops (verified in tgnet source):
     *  1) push connection disabled by default -> after CONNECTION_BACKGROUND_KEEP_TIME
     *     (10s) paused, tgnet suspends ALL sockets and stops receiving updates until
     *     the app is resumed ("Updating..." then late reply).
     *  2) a failed getDifference / resetDialogs can leave isUpdating stuck -> permanent
     *     "Updating..." title (same as NagramXF#236 / Telegram#2285).
     *  3) network switches can leave the client in Connecting/WaitingForNetwork.
     *
     * This watchdog (a) forces the persistent push connection for bots, (b) starts the
     * keep-alive service, (c) clears stuck Updating state, (d) forces a network resume
     * when stuck connecting, (e) keeps a warm socket with a light periodic request.
     */
    object BotConnectionWatchdog {
        private const val INTERVAL_MS = 20_000L
        private const val UPDATING_STUCK_MS = 45_000L
        private const val CONNECT_STUCK_MS = 90_000L
        private const val PROACTIVE_DIFF_MS = 60_000L
        private val handler = android.os.Handler(android.os.Looper.getMainLooper())
        private var started = false
        private val lastDifference = HashMap<Int, Long>()
        private val updatingSince = HashMap<Int, Long>()
        private val connectingSince = HashMap<Int, Long>()
        private val pushEnforced = HashMap<Int, Boolean>()

        @JvmStatic
        @Synchronized
        fun start() {
            if (started) return
            started = true
            // keep the process alive so connections survive backgrounding
            try {
                val ctx = ApplicationLoader.applicationContext
                ctx.startService(android.content.Intent(ctx, org.telegram.messenger.NotificationsService::class.java))
            } catch (t: Throwable) {
                FileLog.e(t)
            }
            handler.postDelayed(runnable, INTERVAL_MS)
        }

        private val runnable = object : Runnable {
            override fun run() {
                try {
                    for (a in 0 until org.telegram.messenger.UserConfig.MAX_ACCOUNT_COUNT) {
                        val config = org.telegram.messenger.UserConfig.getInstance(a)
                        if (!config.isClientActivated) continue
                        val user = config.getCurrentUser() ?: continue
                        val isBot = user.bot
                        val cm = ConnectionsManager.getInstance(a)
                        val mc = org.telegram.messenger.MessagesController.getInstance(a)
                        val now = android.os.SystemClock.elapsedRealtime()

                        // (a) enforce persistent push connection for bot accounts
                        if (isBot && pushEnforced[a] != true) {
                            try {
                                cm.setPushConnectionEnabled(true)
                                pushEnforced[a] = true
                            } catch (t: Throwable) {
                                FileLog.e(t)
                            }
                        }

                        val state = cm.getConnectionState()

                        // (c) stuck "Updating..." -> clear and let the next cycle retry
                        if (state == ConnectionsManager.ConnectionStateUpdating) {
                            val since = updatingSince[a]
                            if (since == null) {
                                updatingSince[a] = now
                            } else if (now - since > UPDATING_STUCK_MS) {
                                updatingSince.remove(a)
                                org.telegram.messenger.Utilities.stageQueue.postRunnable {
                                    try {
                                        mc.gettingDifference = false
                                        cm.setIsUpdating(false)
                                    } catch (t: Throwable) {
                                        FileLog.e(t)
                                    }
                                }
                            }
                        } else {
                            updatingSince.remove(a)
                        }

                        // (d) stuck connecting while the network is actually available
                        val networkOnline = try { ApplicationLoader.isNetworkOnline() } catch (t: Throwable) { true }
                        if (networkOnline && (state == ConnectionsManager.ConnectionStateConnecting ||
                                    state == ConnectionsManager.ConnectionStateConnectingToProxy ||
                                    state == ConnectionsManager.ConnectionStateWaitingForNetwork)) {
                            val since = connectingSince[a]
                            if (since == null) {
                                connectingSince[a] = now
                            } else if (now - since > CONNECT_STUCK_MS) {
                                connectingSince.remove(a)
                                try {
                                    cm.resumeNetworkMaybe()
                                } catch (t: Throwable) {
                                    FileLog.e(t)
                                }
                            }
                        } else {
                            connectingSince.remove(a)
                        }

                        // (e) warm socket + proactive catch-up, only while actively connected
                        //     (requests issued while tgnet is asleep just queue up and leave
                        //      isUpdating set, which is exactly the "Updating..." hang)
                        if (isBot && state == ConnectionsManager.ConnectionStateConnected) {
                            val last = lastDifference[a] ?: 0L
                            if (now - last > PROACTIVE_DIFF_MS) {
                                lastDifference[a] = now
                                val req = TLRPC.TL_users_getUsers()
                                req.id.add(TLRPC.TL_inputUserSelf())
                                cm.sendRequest(req) { _, _ -> }
                                mc.getDifference()
                            }
                        }
                    }
                } catch (t: Throwable) {
                    FileLog.e(t)
                }
                handler.postDelayed(this, INTERVAL_MS)
            }
        }
    }

}
