package dev.ozvia.app.vpn

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.ozvia.app.MainActivity
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.Status

/** Quick Settings tile: one tap on/off from the notification shade. */
class OzviaTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        Shield.init(this)
        val tile = qsTile ?: return
        val status = Shield.state.value.status
        tile.state = when (status) { Status.ON, Status.CONNECTING -> Tile.STATE_ACTIVE; else -> Tile.STATE_INACTIVE }
        tile.subtitle = when (status) { Status.ON -> "On"; Status.CONNECTING -> "Starting"; Status.ERROR -> "Error"; else -> "Off" }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        Shield.init(this)
        when (Shield.state.value.status) {
            Status.ON, Status.CONNECTING -> runCatching { OzviaVpnService.stop(this) }
            else -> {
                if (runCatching { VpnService.prepare(this) }.getOrNull() == null) {
                    runCatching { OzviaVpnService.start(this) }
                } else {
                    // First use needs the system consent dialog, which only an activity can show.
                    val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.EXTRA_CONNECT, true)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        startActivityAndCollapse(PendingIntent.getActivity(this, 2, intent, PendingIntent.FLAG_IMMUTABLE))
                    } else {
                        @Suppress("DEPRECATION") startActivityAndCollapse(intent)
                    }
                }
            }
        }
        qsTile?.let { it.state = Tile.STATE_UNAVAILABLE; it.updateTile() }
    }
}

/** Starts the shield after reboot / app update when the user enabled it and consent already exists. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Shield.init(context)
        if (!Shield.settings.value.startOnBoot) return
        if (runCatching { VpnService.prepare(context) }.getOrNull() != null) return
        runCatching { OzviaVpnService.start(context) }
    }
}
