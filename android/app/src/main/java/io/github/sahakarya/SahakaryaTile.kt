package io.github.sahakarya

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * The Sahakarya tile in the pull-down Quick Settings panel (next to Wi-Fi and Bluetooth).
 * Tap: remote control on/off for every connected AI. Long-press: opens the Sahakarya app.
 * Subtitle: Off · Ready · "<AI> is controlling".
 */
class SahakaryaTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    override fun onClick() {
        super.onClick()
        val prefs = Prefs(this)
        if (!prefs.enabled) {
            val problem = when {
                !prefs.paired -> true
                !serviceOn(this) -> true
                else -> false
            }
            if (problem) {
                // Not set up yet: open the app, which shows what is missing.
                openApp(Intent(this, MainActivity::class.java))
                return
            }
        }
        prefs.enabled = !prefs.enabled
        prefs.status = if (prefs.enabled) "Connecting…" else "Remote control is off"
        render()
    }

    private fun render() {
        val tile = qsTile ?: return
        val prefs = Prefs(this)
        val busy = prefs.controller.isNotBlank() &&
            System.currentTimeMillis() - prefs.controllerAt < BUSY_MS
        tile.icon = Icon.createWithResource(this, R.drawable.ic_sahakarya_tile)
        tile.label = "Sahakarya"
        tile.state = if (prefs.enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        val sub = when {
            !prefs.paired || !serviceOn(this) -> "Set up"
            !prefs.enabled -> "Off"
            busy -> "${prefs.controller} is controlling"
            else -> "Ready"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = sub
        tile.contentDescription = "Sahakarya remote control: $sub"
        tile.updateTile()
    }

    @Suppress("DEPRECATION")
    private fun openApp(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 3, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
        } else {
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        private const val BUSY_MS = 10_000L

        /** Ask the system to redraw the tile (switch changed, a new AI took over). Safe anywhere. */
        fun refresh(ctx: Context) = try {
            requestListeningState(ctx, ComponentName(ctx, SahakaryaTile::class.java))
        } catch (_: Exception) {
        }

        fun serviceOn(ctx: Context): Boolean {
            val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?: return false
            return enabled.split(':').any { it.startsWith("${ctx.packageName}/", ignoreCase = true) }
        }
    }
}
