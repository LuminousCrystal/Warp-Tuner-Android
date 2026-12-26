package io.wtune

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile as QsTile
import android.service.quicksettings.TileService

open class Tile : TileService() {
    override fun onStartListening() = show()

    private fun show() {
        qsTile?.apply { state = if (Vpn.connected) QsTile.STATE_ACTIVE else QsTile.STATE_INACTIVE; updateTile() }
    }

    override fun onClick() {
        val endpoint = Vpn.prefs.getString("endpoint", null)
        // Permission and first-time setup need the app's screen.
        if (!Vpn.connected && (endpoint == null || VpnService.prepare(this) != null)) return open()
        Thread {
            runCatching { if (Vpn.connected) Vpn.down() else Vpn.up(endpoint!!) }
            mainExecutorCompat { show() }
        }.start()
    }

    private fun mainExecutorCompat(block: () -> Unit) {
        android.os.Handler(mainLooper).post(block)
    }

    @Suppress("DEPRECATION")
    protected fun open() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34)
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        else startActivityAndCollapse(intent)
    }
}

class ScanTile : Tile() {
    override fun onStartListening() {
        qsTile?.apply { state = QsTile.STATE_INACTIVE; updateTile() }
    }

    override fun onClick() {
        if (VpnService.prepare(this) != null) return open()
        val intent = Intent(this, Monitor::class.java).setAction("rescan")
        runCatching { if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent) }
            .onFailure { open() }
    }
}
