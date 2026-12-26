package io.wtune

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.ConcurrentHashMap
import java.net.URL

class Monitor : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    companion object {
        @Volatile private var rescanning = false

        /** Runs the monitor only while it is enabled and the tunnel is up. */
        fun sync(c: Context) {
            if (rescanning) return
            val intent = Intent(c, Monitor::class.java)
            runCatching {
                if (!Vpn.prefs.getBoolean("failover", false) || !Vpn.connected) c.stopService(intent)
                else if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(intent)
                else c.startService(intent)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val note = note("Watching the tunnel")
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, note)
        if (intent?.action == "rescan") {
            if (!rescanning) {
                rescanning = true
                scope.launch {
                    try { recover(true) } finally { rescanning = false }
                    // Without failover there is nothing left to watch.
                    if (!Vpn.prefs.getBoolean("failover", false)) stopSelf()
                    else if (job == null) job = scope.launch { watch() }
                }
            }
        } else if (job == null) job = scope.launch { watch() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        rescanning = false
        scope.cancel()
    }

    @Suppress("DEPRECATION")
    private fun note(text: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel("monitor", "Failover", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "monitor")
        } else Notification.Builder(this)
        return builder.setSmallIcon(R.drawable.glyph).setContentTitle("WARP Tuner").setContentText(text).setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    private fun show(text: String) = getSystemService(NotificationManager::class.java).notify(1, note(text))

    private fun healthy() = Vpn.connected && runCatching {
        val c = URL("https://1.1.1.1/cdn-cgi/trace").openConnection()
        c.connectTimeout = 5000
        c.readTimeout = 5000
        c.getInputStream().bufferedReader().use { r -> r.readText().let { "warp=on" in it || "warp=plus" in it } }
    }.getOrDefault(false)

    private suspend fun watch() {
        val networks = ConcurrentHashMap.newKeySet<Network>()
        val changes = Channel<Unit>(Channel.CONFLATED)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { networks.add(network); changes.trySend(Unit) }
            override fun onLost(network: Network) { networks.remove(network); changes.trySend(Unit) }
        }
        val cm = getSystemService(ConnectivityManager::class.java)
        // The default request matches networks with internet that are not VPNs.
        cm.registerNetworkCallback(NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), callback)
        try {
            var failures = 0
            var last = -300_000L
            var received = 0L
            while (true) {
                if (networks.isEmpty()) {
                    show("Waiting for a network")
                    failures = 0
                    changes.receive()
                    continue
                }
                val saver = getSystemService(PowerManager::class.java).isPowerSaveMode || cm.isActiveNetworkMetered
                val wait = if (failures > 0) 10_000L else if (saver) 120_000L else 30_000L
                val changed = withTimeoutOrNull(wait) { changes.receive() } != null
                if (changed) delay(5000) // Let the new network settle.
                if (networks.isEmpty()) continue
                // Another VPN took over, or permission was withdrawn.
                if (VpnService.prepare(this) != null) return stopSelf()
                val now = if (Vpn.connected) Vpn.backend.getStatistics(Vpn).totalRx() else 0L
                val traffic = !changed && now > received
                if (traffic || healthy()) {
                    failures = 0
                    show("Tunnel is healthy")
                } else if (++failures >= 3 && SystemClock.elapsedRealtime() - last >= 300_000) {
                    last = SystemClock.elapsedRealtime()
                    failures = 0
                    recover()
                }
                // Read again so the probe's own reply does not count as traffic.
                received = if (Vpn.connected) Vpn.backend.getStatistics(Vpn).totalRx() else 0L
            }
        } finally {
            cm.unregisterNetworkCallback(callback)
        }
    }

    private fun log(text: String) {
        Diag.event("Failover: $text")
        val time = java.text.DateFormat.getDateTimeInstance().format(java.util.Date())
        Vpn.prefs.edit().putString("lastFailover", "$time: $text").apply()
    }

    private suspend fun recover(rescan: Boolean = Vpn.prefs.getBoolean("rescan", false)) {
        val generation = Vpn.generation
        val current = Vpn.prefs.getString("endpoint", "")
        show("Recovering. Traffic may be unprotected.")
        runCatching { Vpn.drop() }
        val list = runCatching {
            if (rescan) scan(Vpn.account()) {}.map { it.endpoint }
                .also { Vpn.prefs.edit().putString("candidates", it.joinToString(",")).apply() }
            else Vpn.prefs.getString("candidates", "")!!.split(",").filter { it.isNotEmpty() && it != current }
        }.getOrDefault(emptyList())
        // The current server is the last resort.
        for (e in list.take(3) + listOfNotNull(current)) {
            if (generation != Vpn.generation) return
            if (runCatching { Vpn.up(e, generation) }.isSuccess) {
                log("Reconnected to $e")
                return show("Reconnected to $e")
            }
        }
        log("Recovery failed")
        show("Tunnel is down. You are not protected.")
    }
}
