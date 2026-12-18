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
 * MoGram PRO self-updater: asks the MoGram API server for the latest release
 * (GET /api/latest → {version_code, apk_url, notes}), compares it with the running
 * app, downloads the APK and hands it to the package installer. Updates are
 * published from the MoGram Telegram bot (/upload) on the same server.
 */
object MoGramUpdater {

    // عنوان سيرفر MoGram (HTTP مقصود — usesCleartextTraffic=true في الـmanifest)
    const val SERVER_BASE = "http://147.135.213.131:20304"

    // السر المشترك مع السيرفر — يُستخدم للتحقق من توقيع استجابة /api/latest
    // (HMAC-SHA256) ولتوقيع النبضات، فيرفض التطبيق أي استجابة معدّلة على الشبكة.
    const val API_SECRET = "3a9ce36d74641debc202aa1c7cc7573d"

    private const val API_URL = "$SERVER_BASE/api/latest"
    private const val PREFS = "mogramupdater"

    class UpdateInfo(
        val versionCode: Int,
        val apkUrl: String,
        val tagName: String,
        val notes: String?,
        val sha256: String = "",
        val mandatory: Boolean = false
    )

    fun interface CheckCallback {
        fun onResult(info: UpdateInfo?, error: String?)
    }

    private fun hmacSign(data: String): String {
        return try {
            val mac = javax.crypto.Mac.getInstance("HmacSHA256")
            mac.init(javax.crypto.spec.SecretKeySpec(API_SECRET.toByteArray(), "HmacSHA256"))
            mac.doFinal(data.toByteArray()).joinToString("") { "%02x".format(it) }
        } catch (t: Throwable) {
            FileLog.e(t)
            ""
        }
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
                conn.setRequestProperty("User-Agent", "MoGramPRO-Updater")
                if (conn.responseCode != 200) {
                    error = "HTTP " + conn.responseCode
                } else {
                    val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    val json = JSONObject(body)
                    val vc = json.optInt("version_code", 0)
                    val apkUrl = json.optString("apk_url")
                    val sha = json.optString("sha256")
                    val notes = json.optString("notes")
                    val mandatory = json.optInt("mandatory", 0) == 1
                    val rcvSign = json.optString("sign")
                    if (vc <= 0 || apkUrl.isEmpty()) {
                        error = "bad server response"
                    } else if (rcvSign.isEmpty() ||
                        !hmacSign("$vc|$apkUrl|$sha|$notes|${if (mandatory) 1 else 0}")
                            .equals(rcvSign, ignoreCase = true)
                    ) {
                        error = "invalid response signature"
                    } else {
                        result = UpdateInfo(vc, apkUrl, "build-$vc", notes, sha, mandatory)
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
            if (!info.mandatory) {
                dialog.setNegativeButton(LocaleController.getString(R.string.MoGramUpdateLater), null)
            }
            dialog.setCancelable(!info.mandatory)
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
                    } else if (info.sha256.isNotEmpty()) {
                        val digest = java.security.MessageDigest.getInstance("SHA-256")
                            .digest(file.inputStream().use { it.readBytes() })
                        val hex = digest.joinToString("") { "%02x".format(it) }
                        if (!hex.equals(info.sha256, ignoreCase = true)) {
                            errorText = "integrity check failed"
                            file.delete()
                            file = null
                        } else {
                            ok = true
                        }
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
