package io.github.sahakarya

import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * "New version available" pop-up.
 *
 * The relay site publishes /app-release.json ({versionCode, version, notes[], url}) whenever a
 * new build ships. The app compares it with its own versionCode; if newer, the app screen shows
 * a pop-up with what's new, and the background service posts one notification per version.
 * "Update" opens the GitHub release download in the browser (the repo is private, so it uses
 * the user's signed-in browser).
 */
object Updates {

    data class Release(val code: Long, val version: String, val notes: List<String>, val url: String)

    private const val CHANNEL = "updates"
    private const val NOTIF_ID = 8
    private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L // service checks at most every 6 h

    /** Blocking network call; never call on the main thread. */
    fun fetch(relayUrl: String): Release? = try {
        val c = URL("$relayUrl/app-release.json").openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("cache-control", "no-cache")
        val body = c.inputStream.bufferedReader().use { it.readText() }
        c.disconnect()
        val j = JSONObject(body)
        val notes = j.optJSONArray("notes")
        Release(
            code = j.getLong("versionCode"),
            version = j.getString("version"),
            notes = (0 until (notes?.length() ?: 0)).map { notes!!.getString(it) },
            url = j.getString("url"),
        )
    } catch (_: Exception) {
        null
    }

    fun installedCode(ctx: Context): Long =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sahakarya", Context.MODE_PRIVATE)

    /** App screen: check in the background, then show the pop-up if there's something new. */
    fun checkAndPrompt(activity: Activity, relayUrl: String) {
        Thread {
            val r = fetch(relayUrl) ?: return@Thread
            if (r.code <= installedCode(activity)) return@Thread
            if (prefs(activity).getLong("updateLaterFor", 0L) == r.code &&
                System.currentTimeMillis() - prefs(activity).getLong("updateLaterAt", 0L) < 12 * 3600_000L
            ) return@Thread // "Later" was pressed recently for this version
            Handler(Looper.getMainLooper()).post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                showDialog(activity, r)
            }
        }.start()
    }

    private fun showDialog(activity: Activity, r: Release) {
        val msg = buildString {
            append("Version ${r.version} is ready.\n\nWhat's new:\n")
            r.notes.forEach { append("• ").append(it).append('\n') }
            append("\nTap Update, download Sahakarya.apk, then open it and tap Install. ")
            append("Remote control switches off during the install — turn it on again after.")
        }
        AlertDialog.Builder(activity)
            .setTitle("Update available")
            .setMessage(msg)
            .setPositiveButton("Update") { _, _ -> open(activity, r.url) }
            .setNegativeButton("Later") { _, _ ->
                prefs(activity).edit()
                    .putLong("updateLaterFor", r.code)
                    .putLong("updateLaterAt", System.currentTimeMillis())
                    .apply()
            }
            .show()
    }

    private fun open(ctx: Context, url: String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    /**
     * Background service: at most every 6 h, and one notification per new version.
     * Call from a worker thread.
     */
    fun maybeNotify(ctx: Context, relayUrl: String) {
        val p = prefs(ctx)
        if (System.currentTimeMillis() - p.getLong("updateCheckedAt", 0L) < CHECK_EVERY_MS) return
        p.edit().putLong("updateCheckedAt", System.currentTimeMillis()).apply()
        val r = fetch(relayUrl) ?: return
        if (r.code <= installedCode(ctx) || p.getLong("updateNotifiedFor", 0L) == r.code) return
        p.edit().putLong("updateNotifiedFor", r.code).apply()

        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val openApp = PendingIntent.getActivity(
            ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_sahakarya)
            .setContentTitle("Sahakarya ${r.version} is available")
            .setContentText(r.notes.firstOrNull() ?: "Tap to see what's new")
            .setStyle(Notification.BigTextStyle().bigText(r.notes.joinToString("\n") { "• $it" }))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(NOTIF_ID, n)
        } catch (_: SecurityException) {
        }
    }
}
