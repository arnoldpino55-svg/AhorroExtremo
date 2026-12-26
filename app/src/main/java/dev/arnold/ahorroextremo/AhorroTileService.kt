package dev.arnold.ahorroextremo

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Samsung Quick Settings Tile ("Ahorro extremo").
 * 1 tap opens MainActivity directly into the Xiaomi activation (or deactivation) transition.
 */
class AhorroTileService : TileService() {
    companion object {
        fun requestUpdate(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, AhorroTileService::class.java))
            }
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val active = Prefs.modeActive(this)
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (active) {
                putExtra(MainActivity.EXTRA_AUTO_DEACTIVATE, true)
            } else {
                putExtra(MainActivity.EXTRA_AUTO_ACTIVATE, true)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this, 501, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            runCatching { startActivityAndCollapse(pi) }
        } else {
            @Suppress("DEPRECATION")
            runCatching { startActivityAndCollapse(intent) }
        }
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val active = Prefs.modeActive(this)
        tile.label = "Ahorro extremo"
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) "Activo" else "Desactivado"
        }
        tile.updateTile()
    }
}
