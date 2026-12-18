package com.exteragram.messenger.utils

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import org.json.JSONObject
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.BuildVars
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * MoGram PRO self-updater: checks GitHub Releases of the MoGram repo, compares the
 * release versionCode (tag "build-<N>" or "versionCode: N" in the release body) with
 * the running app, downloads the APK asset and hands it to the package installer.
 */
object MoGramUpdater {

    const val UPDATE_REPO = "engFdajaf/hhgggdhguhgfjhjfhghfjgukukk640jsv"
    private const val API_URL = "https://api.github.com/repos/$UPDATE_REPO/releases/latest"
    private const val PREFS = "mogramupdater"

    class UpdateInfo(val versionCode: Int, val apkUrl: String, val tagName: String, val notes: String?)

    fun interface CheckCallback {
        fun onResult(info: UpdateInfo?, error: String?)
    }

    private fun currentVersionCode(): Int = BuildVars.BUILD_VERSION

    private fun hasUpdate(info: UpdateInfo): Boolean = info.versionCode > currentVersionCode()

    @JvmStatic
    fun checkLatest(callback: CheckCallback) {
        Thread {
            var result: UpdateInfo? = null
            var error: String? = null
            var connection: HttpURLConnection? = null
            try {
                val conn = URL(API_URL).openConnection() as HttpURLConnection
                connection = conn
                conn.connectTimeout = 10000
                conn.readTimeout = 15000
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("User-Agent", "MoGramPRO-Updater")
                if (conn.responseCode != 200) {
                    error = "HTTP " + conn.responseCode
                } else {
                    val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    val json = JSONObject(body)
                    val tag = json.optString("tag_name")
                    val releaseBody = json.optString("body")
                    val assets = json.getJSONArray("assets")
                    var apkUrl: String? = null
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url")
                            break
                        }
                    }
                    if (apkUrl == null) {
                        error = "no apk asset"
                    } else {
                        var vc = Regex("build-(\\d+)").find(tag)?.groupValues?.get(1)?.toIntOrNull()
                        if (vc == null) {
                            vc = Regex("versionCode\\s*[:=]?\\s*(\\d+)", RegexOption.IGNORE_CASE)
                                .find(releaseBody)?.groupValues?.get(1)?.toIntOrNull()
                        }
                        if (vc == null) {
                            error = "no versionCode in release"
                        } else {
                            result = UpdateInfo(vc, apkUrl, tag, releaseBody)
                        }
                    }
                }
            } catch (t: Throwable) {
                FileLog.e(t)
                error = t.message ?: "network error"
            } finally {
                connection?.disconnect()
            }
            val r = result
            val e = error
            AndroidUtilities.runOnUIThread { callback.onResult(r, e) }
        }.start()
    }

    /** Manual check from settings: spinner, then a result dialog. */
    @JvmStatic
    fun checkManually(activity: Activity?) {
        if (activity == null || activity.isFinishing) return
        var progressDialog: AlertDialog? = null
        try {
            progressDialog = AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER)
            progressDialog.setMessage(LocaleController.getString(R.string.Loading))
            progressDialog.show()
        } catch (t: Throwable) {
            FileLog.e(t)
        }
        checkLatest { info, error ->
            try {
                progressDialog?.dismiss()
            } catch (ignore: Throwable) {}
            if (activity.isFinishing) return@checkLatest
            when {
                error != null || info == null -> showInfo(activity, LocaleController.getString(R.string.MoGramUpdateCheckFail), error ?: "")
                !hasUpdate(info) -> showInfo(activity, LocaleController.getString(R.string.MoGramUpdateLatest), "build " + currentVersionCode())
                else -> showUpdateDialog(activity, info)
            }
        }
    }

    /** Silent check once per 24h, called from LaunchActivity. */
    @JvmStatic
    fun autoCheck(activity: Activity?) {
        if (activity == null || activity.isFinishing) return
        try {
            val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            if (now - prefs.getLong("lastCheck", 0) < 24L * 60 * 60 * 1000) return
            prefs.edit().putLong("lastCheck", now).apply()
        } catch (t: Throwable) {
            return
        }
        checkLatest { info, _ ->
            if (activity.isFinishing || activity.isDestroyed) return@checkLatest
            if (info != null && hasUpdate(info)) {
                showUpdateDialog(activity, info)
            }
        }
    }

    private fun showUpdateDialog(activity: Activity, info: UpdateInfo) {
        try {
            val notes = info.notes?.lineSequence()
                ?.filter { it.isNotBlank() && !it.startsWith("versionCode", ignoreCase = true) }
                ?.take(5)?.joinToString("\n").orEmpty()
            val dialog = AlertDialog(activity, AlertDialog.ALERT_TYPE_MESSAGE)
            dialog.setTitle(LocaleController.getString(R.string.MoGramUpdateAvailable) + " — build " + info.versionCode)
            dialog.setMessage(if (notes.isEmpty()) LocaleController.getString(R.string.MoGramUpdateTapDownload) else notes)
            dialog.setPositiveButton(LocaleController.getString(R.string.MoGramUpdateDownload)) { _, _ ->
                downloadAndInstall(activity, info)
            }
            dialog.setNegativeButton(LocaleController.getString(R.string.MoGramUpdateLater), null)
            dialog.show()
        } catch (t: Throwable) {
            FileLog.e(t)
        }
    }

    private fun showInfo(activity: Activity, title: String, detail: String) {
        try {
            val dialog = AlertDialog(activity, AlertDialog.ALERT_TYPE_MESSAGE)
            dialog.setTitle(title)
            dialog.setMessage(detail)
            dialog.setPositiveButton(LocaleController.getString(R.string.OK), null)
            dialog.show()
        } catch (t: Throwable) {
            FileLog.e(t)
        }
    }

    /** Downloads the APK and fires the package installer. */
    @JvmStatic
    fun downloadAndInstall(activity: Activity, info: UpdateInfo) {
        if (activity.isFinishing) return
        var progressDialog: AlertDialog? = null
        try {
            progressDialog = AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER)
            progressDialog.setMessage(LocaleController.getString(R.string.MoGramUpdateDownloading))
            progressDialog.show()
        } catch (t: Throwable) {
            FileLog.e(t)
        }
        Thread {
            var ok = false
            var errorText: String? = null
            var file: File? = null
            try {
                val context = activity.applicationContext
                file = File(context.cacheDir, "MoGramPRO_" + info.versionCode + ".apk")
                val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", "MoGramPRO-Updater")
                if (conn.responseCode != 200) {
                    errorText = "HTTP " + conn.responseCode
                } else {
                    val total = conn.contentLengthLong
                    conn.inputStream.use { input ->
                        java.io.FileOutputStream(file).use { out ->
                            val buf = ByteArray(64 * 1024)
                            var read: Int
                            var done = 0L
                            var lastPercent = -10
                            while (true) {
                                read = input.read(buf)
                                if (read < 0) break
                                out.write(buf, 0, read)
                                done += read
                                if (total > 0) {
                                    val percent = (done * 100 / total).toInt()
                                    if (percent >= lastPercent + 10) {
                                        lastPercent = percent
                                        val p = percent
                                        AndroidUtilities.runOnUIThread {
                                            try {
                                                progressDialog?.setMessage(LocaleController.getString(R.string.MoGramUpdateDownloading) + " $p%")
                                            } catch (ignore: Throwable) {}
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (file.length() < 1024 * 1024) {
                        errorText = "download truncated"
                        file.delete()
                        file = null
                    } else {
                        ok = true
                    }
                }
                conn.disconnect()
            } catch (t: Throwable) {
                FileLog.e(t)
                errorText = t.message
                file?.delete()
            }
            val f = file
            val success = ok
            val err = errorText
            AndroidUtilities.runOnUIThread {
                try {
                    progressDialog?.dismiss()
                } catch (ignore: Throwable) {}
                if (activity.isFinishing) return@runOnUIThread
                if (success && f != null) {
                    installApk(activity, f)
                } else {
                    showInfo(activity, LocaleController.getString(R.string.MoGramUpdateCheckFail), err ?: "")
                }
            }
        }.start()
    }

    private fun installApk(activity: Activity, file: File) {
        try {
            val context = activity.applicationContext
            val uri: Uri = FileProvider.getUriForFile(context, context.packageName + ".provider", file)
            val intent = Intent(Intent.ACTION_VIEW)
            intent.setDataAndType(uri, "application/vnd.android.package-archive")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                try {
                    val settings = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                        .setData(Uri.parse("package:" + context.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(settings)
                } catch (t: Throwable) {
                    FileLog.e(t)
                }
                return
            }
            context.startActivity(intent)
        } catch (t: Throwable) {
            FileLog.e(t)
        }
    }
}
