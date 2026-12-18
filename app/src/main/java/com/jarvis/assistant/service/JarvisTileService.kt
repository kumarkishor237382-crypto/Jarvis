package com.jarvis.assistant.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.ui.orb.OrbState

/**
 * Quick Settings tile allowing the user to wake or stop Jarvis from anywhere on Android.
 */
class JarvisTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val controller = JarvisController.getInstance(applicationContext)
        val active = controller.orbState.value != OrbState.STANDBY

        if (active || controller.prefs.isWakeWordEnabled()) {
            controller.toggleManualSession()
            qsTile?.let { tile ->
                tile.state = if (active) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
                tile.label = "Jarvis"
                tile.updateTile()
            }
            return
        }

        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            action = ACTION_QUICK_ENGAGE
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                TILE_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            @SuppressLint("StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val active = JarvisController.getInstance(applicationContext).orbState.value != OrbState.STANDBY
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Jarvis"
        tile.updateTile()
    }

    companion object {
        const val ACTION_QUICK_ENGAGE = "com.jarvis.assistant.ACTION_QUICK_ENGAGE"
        private const val TILE_REQUEST_CODE = 3001
    }
}
