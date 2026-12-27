package io.wtune

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.runtime.*
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Vpn.init(this)
        Diag.init(this)
        // Lets Android's always-on VPN restart the tunnel.
        GoBackend.setAlwaysOnCallback {
            Thread { Vpn.prefs.getString("endpoint", null)?.let { runCatching { Vpn.up(it) } } }.start()
        }
    }
}

private const val PUBLIC_V4 = "0.0.0.0/5, 8.0.0.0/7, 11.0.0.0/8, 12.0.0.0/6, 16.0.0.0/4, 32.0.0.0/3, 64.0.0.0/2, 128.0.0.0/3, 160.0.0.0/5, 168.0.0.0/6, 172.0.0.0/12, 172.32.0.0/11, 172.64.0.0/10, 172.128.0.0/9, 173.0.0.0/8, 174.0.0.0/7, 176.0.0.0/4, 192.0.0.0/9, 192.128.0.0/11, 192.160.0.0/13, 192.169.0.0/16, 192.170.0.0/15, 192.172.0.0/14, 192.176.0.0/12, 192.192.0.0/10, 193.0.0.0/8, 194.0.0.0/7, 196.0.0.0/6, 200.0.0.0/5, 208.0.0.0/4"

object Vpn : Tunnel {
    var connected by mutableStateOf(false)
        private set
    lateinit var prefs: SharedPreferences
        private set
    lateinit var backend: GoBackend
        private set
    private lateinit var app: Context

    fun init(c: Context) {
        app = c
        prefs = c.getSharedPreferences("warp2", Context.MODE_PRIVATE)
        backend = GoBackend(c)
    }
    override fun getName() = "warp"
    var since = 0L
        private set
    override fun onStateChange(newState: Tunnel.State) {
        if (newState == Tunnel.State.UP) since = android.os.SystemClock.elapsedRealtime()
        connected = newState == Tunnel.State.UP
    }

    fun account(force: Boolean = false): Account {
        prefs.getString("key", null)?.takeUnless { force }?.let {
            return Account(it, prefs.getString("peer", "")!!, prefs.getString("v4", "")!!, prefs.getString("v6", "")!!)
        }
        return register().also {
            prefs.edit().putString("key", it.privateKey).putString("peer", it.peerKey)
                .putString("v4", it.v4).putString("v6", it.v6).apply()
        }
    }

    @Volatile var generation = 0
        private set

    /** A standard WireGuard file for other apps. Contains the private key. */
    fun exportConfig(): String {
        val a = account()
        val endpoint = prefs.getString("endpoint", null) ?: error("Connect once first")
        val address = "${a.v4}/32" + if (a.v6.isEmpty()) "" else ", ${a.v6}/128"
        return listOf("[Interface]", "PrivateKey = ${a.privateKey}", "Address = $address",
            "DNS = ${dns()}", "MTU = ${prefs.getInt("mtu", 1280)}", "",
            "[Peer]", "PublicKey = ${a.peerKey}", "AllowedIPs = 0.0.0.0/0, ::/0",
            "Endpoint = $endpoint", "PersistentKeepalive = 25", "").joinToString("\n")
    }

    private fun dns() = if (prefs.getBoolean("adblock", false)) "94.140.14.14, 94.140.15.15"
        else prefs.getString("dns", "1.1.1.1, 1.0.0.1")

    private fun blockedApps(): List<String> =
        if (android.os.Build.VERSION.SDK_INT < 29 || !prefs.getBoolean("firewall", false)) emptyList()
        else prefs.getStringSet("blocked", emptySet())!!.filter { app.packageManager.getLaunchIntentForPackage(it) != null }

    /** Takes effect on a running tunnel within seconds. */
    fun applyFirewall() {
        val uids = blockedApps().mapNotNull { runCatching { app.packageManager.getApplicationInfo(it, 0).uid }.getOrNull() }
        com.wireguard.android.backend.Firewall.update(app, uids.toSet())
    }

    /** The user turned it off: stop monitoring and cancel any recovery in progress. */
    fun down() {
        generation++
        if (connected) Diag.event("Disconnected")
        app.stopService(Intent(app, Monitor::class.java))
        drop()
    }

    @Synchronized fun drop() { backend.setState(this, Tunnel.State.DOWN, null) }

    @Synchronized fun up(endpoint: String, expected: Int = generation) {
        if (expected != generation) return
        val a = account()
        val address = "${a.v4}/32" + if (a.v6.isEmpty()) "" else ", ${a.v6}/128"
        val blocked = blockedApps()
        val include = prefs.getBoolean("include", false)
        fun installed(name: String) = app.packageManager.getLaunchIntentForPackage(name) != null
        var excluded = prefs.getStringSet("excluded", emptySet())!!.filter { installed(it) && it !in blocked }
        // Blocked apps must enter the tunnel to be dropped there. The health check must too.
        if (include && excluded.isNotEmpty()) excluded = excluded + blocked + app.packageName
        applyFirewall()
        val lines = mutableListOf(
            "[Interface]", "PrivateKey = ${a.privateKey}", "Address = $address",
            "DNS = ${dns()}", "MTU = ${prefs.getInt("mtu", 1280)}")
        if (excluded.isNotEmpty()) lines += (if (prefs.getBoolean("include", false)) "Included" else "Excluded") + "Applications = ${excluded.joinToString()}"
        val routes = if (prefs.getBoolean("lan", false)) PUBLIC_V4 else "0.0.0.0/0"
        lines += listOf("[Peer]", "PublicKey = ${a.peerKey}", "AllowedIPs = $routes, ::/0",
            "Endpoint = $endpoint", "PersistentKeepalive = 25")
        backend.setState(this, Tunnel.State.UP, Config.parse(lines.joinToString("\n").byteInputStream()))
        repeat(32) {
            if (backend.getStatistics(this).totalRx() > 0) {
                prefs.edit().putString("endpoint", endpoint).apply()
                Monitor.sync(app)
                Diag.event("Connected to $endpoint")
                return
            }
            Thread.sleep(250)
        }
        drop()
        Diag.event("No handshake reply from $endpoint")
        error("No handshake reply from $endpoint")
    }
}
