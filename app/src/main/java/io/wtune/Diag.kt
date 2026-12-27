package io.wtune

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import java.util.Date

/** Local troubleshooting notes. Nothing leaves the phone unless the user copies the report. */
object Diag {
    private lateinit var app: Context
    private val store get() = app.getSharedPreferences("diag", Context.MODE_PRIVATE)
    private fun stamp() = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(Date())

    fun init(c: Context) {
        app = c
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // commit, not apply: the process is about to die.
            runCatching { store.edit().putString("crash", "${stamp()} ${error.stackTraceToString().take(4000)}").commit() }
            previous?.uncaughtException(thread, error)
        }
    }

    @Synchronized fun event(text: String) {
        val old = store.getString("events", "")!!.lines().filter { it.isNotBlank() }
        val line = "${stamp()} ${text.replace('\n', ' ').take(200)}"
        store.edit().putString("events", (old + line).takeLast(30).joinToString("\n")).apply()
    }

    fun error(text: String) {
        store.edit().putString("error", "${stamp()} $text").apply()
        event("Error: $text")
    }

    fun scan(probed: Int, replied: Int, list: List<Result>) {
        val best = list.firstOrNull()?.let { "best %.0f ms, %d%% loss".format(it.rtt, it.loss) } ?: "none passed filters"
        val text = "$probed probed, $replied replied (first 20 retested), $best"
        store.edit().putString("scan", "${stamp()} $text").apply()
        event("Scan: $text")
    }

    private fun network(): String {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val types = cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }
            .filter { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
            .map {
                if (it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) "Wi-Fi"
                else if (it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) "Mobile" else "Other"
            }.distinct()
        return "${types.joinToString().ifEmpty { "None" }}, metered: ${cm.isActiveNetworkMetered}"
    }

    fun report(includeCustom: Boolean): String {
        val p = Vpn.prefs
        val dns = p.getString("dns", "") ?: ""
        val targets = p.getString("targets", "") ?: ""
        val endpoint = p.getString("endpoint", "") ?: ""
        fun custom(value: String, default: String) =
            if (value.isBlank() || value == default) "default" else if (includeCustom) value else "custom"
        val data = if (!Vpn.connected) "not connected" else runCatching {
            Vpn.backend.getStatistics(Vpn).let { "received ${it.totalRx()} B, sent ${it.totalTx()} B" }
        }.getOrDefault("unavailable")
        val settings = listOf("mtu", "lan", "count", "attempts", "timeout", "concurrency", "maxloss", "maxrtt",
            "ports", "include", "failover", "rescan", "adblock", "firewall").joinToString("\n") { "$it=${p.all[it] ?: "default"}" }
        val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName
        var text = """
WARP Tuner $version
Android SDK ${Build.VERSION.SDK_INT}, ${Build.MANUFACTURER} ${Build.MODEL}
Battery Saver: ${app.getSystemService(PowerManager::class.java).isPowerSaveMode}
Network: ${network()}
Connected: ${Vpn.connected}
Data: $data
Endpoint: ${endpoint.ifEmpty { "none" }}
Last error: ${store.getString("error", "none")}
Last scan: ${store.getString("scan", "none")}
Last failover: ${p.getString("lastFailover", "none")}
DNS: ${custom(dns, "1.1.1.1, 1.0.0.1")}
Targets: ${custom(targets, "")}

[Settings]
$settings

[Events]
${store.getString("events", "none")}

[Last crash]
${store.getString("crash", "none")}
""".trim()
        // Redact keys, split tunnel apps and, unless chosen, custom addresses.
        text = text.replace(Regex("[A-Za-z0-9+/]{43}="), "[key]")
        (p.getStringSet("excluded", emptySet())!! + p.getStringSet("blocked", emptySet())!!).forEach { text = text.replace(it, "[app]") }
        if (!includeCustom) {
            (dns.split(",") + targets.split(",", "\n", " ")).map { it.trim() }
                .filter { it.length > 6 && it !in listOf("1.1.1.1", "1.0.0.1") }
                .forEach { text = text.replace(it, "[custom]") }
            val cloudflare = endpoint.startsWith("162.159.") || endpoint.startsWith("188.114.")
            if (endpoint.isNotEmpty() && !cloudflare) text = text.replace(endpoint, "[custom endpoint]")
        }
        return text
    }
}
