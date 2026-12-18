package dev.caraalink.update

import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import dev.aditixl7.BuildConfig
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub's latest tagged Release for something newer than this install,
 * downloads its APK asset and hands it to the system installer.
 */
@Suppress("TooManyFunctions")
object UpdateChecker {

    private const val OWNER = "aditianurulhuda-beep"
    private const val REPO = "AA-XL7"
    private const val CHANNEL_ID = "app_updates"
    private const val NOTIFICATION_ID = 4
    private const val HTTP_TIMEOUT_MS = 5000
    private const val HTTP_OK_FIRST = 200
    private const val HTTP_OK_LAST = 299
    private const val HTTP_NOT_FOUND = 404

    /** [apkUrl] is null if the release has no `.apk` asset attached (nothing to auto-download). */
    private data class UpdateInfo(val title: String, val htmlUrl: String, val apkUrl: String?)

    private fun logger(context: Context) = DiagnosticLogger(context, "update-checker")

    /** Called from MainActivity.onCreate() -- silent unless something newer actually exists. */
    fun checkIfDue(context: Context) {
        if (!AppSettings.updateAutoCheck(context)) return
        checkNow(context, manual = false)
    }

    /** [manual] controls whether a "you're up to date" / error Toast shows; a found update always prompts. */
    fun checkNow(context: Context, manual: Boolean) {
        Thread({
            val result = runCatching { checkLatestRelease() }
            val outcome = result.getOrNull()
            logger(context).log("update check: ${result.exceptionOrNull() ?: outcome ?: "up to date"}")
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                when {
                    result.isFailure -> if (manual) {
                        val message = result.exceptionOrNull()?.message.orEmpty()
                        toast(context, context.getString(dev.aditixl7.R.string.update_check_failed, message))
                    }
                    outcome != null -> promptUpdate(context, outcome)
                    manual -> toast(context, context.getString(dev.aditixl7.R.string.update_latest))
                }
            }
        }, "UpdateChecker").start()
    }

    /**
     * Returns info for a newer tagged release, else null. `/releases/latest`
     * is a hard 404 (not an empty list) when the repo has never had a single
     * Release published. That's "nothing to compare against", not a
     * failure -- treated as up to date, no error surfaced.
     */
    private fun checkLatestRelease(): UpdateInfo? {
        return runCatching { checkViaApi() }.getOrElse {
            // API can 403 (rate limit / blocked). Fall back to the release
            // redirect, which is not rate-limited and still gives the tag.
            checkViaRedirect()
        }
    }

    private fun checkViaApi(): UpdateInfo? {
        val body = get("https://api.github.com/repos/$OWNER/$REPO/releases/latest") ?: return null
        val json = JSONObject(body)
        val tag = json.getString("tag_name").removePrefix("v")
        return if (tag == BuildConfig.VERSION_NAME) {
            null
        } else {
            UpdateInfo("Update available: v$tag", json.getString("html_url"), apkAssetUrl(json))
        }
    }

    private fun checkViaRedirect(): UpdateInfo? {
        val url = URL("https://github.com/$OWNER/$REPO/releases/latest")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = HTTP_TIMEOUT_MS
            readTimeout = HTTP_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AA-Bridge")
        }
        return try {
            conn.responseCode
            val finalUrl = conn.url.toString()
            // final URL looks like .../releases/tag/vX.Y.Z
            val tag = Regex("/releases/tag/v?([^/?#]+)").find(finalUrl)?.groupValues?.get(1)?.removePrefix("v")
            if (tag == null || tag == BuildConfig.VERSION_NAME) {
                null
            } else {
                UpdateInfo(
                    "Update available: v$tag",
                    finalUrl,
                    "https://github.com/$OWNER/$REPO/releases/latest/download/AA-XL7.apk",
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    /** First `.apk` asset's direct download URL, or null if the release has none attached. */
    internal fun apkAssetUrl(release: JSONObject): String? {
        val assets = release.optJSONArray("assets") ?: return null
        return (0 until assets.length()).firstNotNullOfOrNull { i ->
            assets.getJSONObject(i)
                .takeIf { it.getString("name").endsWith(".apk") }
                ?.getString("browser_download_url")
        }
    }

    /** null on a 404 (nothing there to compare against); throws on any other non-2xx. */
    private fun get(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = HTTP_TIMEOUT_MS
            readTimeout = HTTP_TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "AA-Bridge")
        }
        return try {
            when (conn.responseCode) {
                in HTTP_OK_FIRST..HTTP_OK_LAST -> conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                HTTP_NOT_FOUND -> null
                else -> error("HTTP ${conn.responseCode}")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun toast(context: Context, text: String) =
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    /**
     * Shows a popup with a Download button when called while the app is in
     * the foreground (the only caller, MainActivity, always passes itself as
     * an Activity context); also raises a notification covering the case
     * where the check landed while the user wasn't looking at the dialog
     * (e.g. they dismissed it, or the screen was off during the auto-check).
     */
    private fun promptUpdate(context: Context, info: UpdateInfo) {
        notify(context, info)
        val activity = context as? android.app.Activity ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        AlertDialog.Builder(activity)
            .setTitle(info.title)
            .setMessage(
                context.getString(
                    if (info.apkUrl != null) dev.aditixl7.R.string.update_download_prompt
                    else dev.aditixl7.R.string.update_no_apk,
                ),
            )
            .setPositiveButton(dev.aditixl7.R.string.update_download_button) { _, _ ->
                if (info.apkUrl != null) {
                    downloadAndInstall(context, info.apkUrl, info.title)
                } else {
                    openPage(context, info.htmlUrl)
                }
            }
            .setNegativeButton(dev.aditixl7.R.string.update_later, null)
            .show()
    }

    private fun openPage(context: Context, url: String) =
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /**
     * Downloads [apkUrl] via DownloadManager (so it survives the dialog
     * closing and shows its own progress notification), then on completion
     * either launches the system package installer directly (if this app
     * already has the "install unknown apps" grant) or sends the user to
     * the one-time system settings screen to grant it -- can't be skipped,
     * Android gates this at the OS level regardless of what permission this
     * app declares.
     */
    private fun downloadAndInstall(context: Context, apkUrl: String, title: String) {
        val dir = File(context.getExternalFilesDir(null), "updates").apply { mkdirs() }
        val dest = File(dir, "update.apk")
        dest.delete()
        val request = DownloadManager.Request(Uri.parse(apkUrl))
            .setTitle(title)
            .setDescription(context.getString(dev.aditixl7.R.string.update_notification_title))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(dest))
        val manager = context.getSystemService(DownloadManager::class.java)
        val id = manager.enqueue(request)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return
                context.unregisterReceiver(this)
                if (!dest.exists()) {
                    toast(context, context.getString(dev.aditixl7.R.string.update_download_failed))
                    return
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
                val install = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(install)
            }
        }
        // Context.registerReceiver's 3-arg (flags) overload only exists on API
        // 33+ -- this app's minSdk is 29, so that overload doesn't exist to
        // call at all on older devices (not just a flag value question).
        // ContextCompat backports it correctly across the whole range.
        androidx.core.content.ContextCompat.registerReceiver(
            context, receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
        logger(context).log("downloading update APK from $apkUrl")
    }

    private fun notify(context: Context, info: UpdateInfo) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_DEFAULT),
        )
        // Tapping the notification re-opens the app rather than a browser --
        // MainActivity.onCreate() runs checkIfDue() again, which re-shows the
        // download dialog since the same newer version is still out there.
        val intent = Intent(context, context.javaClass).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
        val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(dev.aditixl7.R.drawable.ic_stat_app)
            .setContentTitle(info.title)
            .setSubText(context.getString(dev.aditixl7.R.string.made_by))
            .setContentText(context.getString(dev.aditixl7.R.string.update_tap_to_install))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}
