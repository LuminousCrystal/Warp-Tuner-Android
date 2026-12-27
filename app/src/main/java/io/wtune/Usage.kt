package io.wtune

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class AppData(val name: String, val down: Long, val up: Long)

@Suppress("DEPRECATION")
private fun allowed(c: Context) = c.getSystemService(AppOpsManager::class.java)
    .checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED

/** Reads Android's own counters. The tunnel is not touched. */
@Suppress("DEPRECATION")
private fun load(c: Context, days: Int): List<AppData> {
    val start = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, 1 - days)
    }.timeInMillis
    val totals = HashMap<Int, LongArray>()
    val manager = c.getSystemService(NetworkStatsManager::class.java)
    for (type in listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) runCatching {
        manager.querySummary(type, null, start, System.currentTimeMillis()).use { stats ->
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                val sum = totals.getOrPut(bucket.uid) { LongArray(2) }
                sum[0] += bucket.rxBytes
                sum[1] += bucket.txBytes
            }
        }
    }
    val pm = c.packageManager
    val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val names = pm.queryIntentActivities(launch, 0)
        .associate { it.activityInfo.applicationInfo.uid to it.loadLabel(pm).toString() }
    return totals.entries.groupBy { names[it.key] ?: "System and other apps" }
        .map { (name, list) -> AppData(name, list.sumOf { it.value[0] }, list.sumOf { it.value[1] }) }
        .sortedByDescending { it.down + it.up }
}

private fun size(bytes: Long) = when {
    bytes >= 1_000_000_000 -> "%.2f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1e6)
    else -> "%.0f KB".format(bytes / 1e3)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataUsageCard() {
    var open by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp).clickable { open = true }) {
        ListItem(headlineContent = { Text("Data usage") }, supportingContent = { Text("Download and upload per app") },
            trailingContent = { Text("›") })
    }
    if (!open) return
    val context = LocalContext.current
    var days by remember { mutableIntStateOf(1) }
    var permitted by remember { mutableStateOf(allowed(context)) }
    var apps by remember { mutableStateOf<List<AppData>?>(null) }
    // Reloads on return from Android's permission screen.
    LaunchedEffect(days) {
        (context as ComponentActivity).lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            permitted = allowed(context)
            apps = null
            if (permitted) apps = withContext(Dispatchers.IO) { load(context, days) }
        }
    }
    ModalBottomSheet({ open = false }) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Data usage", style = MaterialTheme.typography.headlineSmall)
            if (!permitted) {
                Text("Android needs you to allow Usage access for WARP Tuner. The numbers stay on your phone.",
                    Modifier.padding(vertical = 12.dp))
                Button({ context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
                    Modifier.padding(bottom = 32.dp)) { Text("Open Usage access") }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "Today", 7 to "7 days", 30 to "30 days").forEach { (n, label) ->
                        FilterChip(days == n, { days = n }, { Text(label) })
                    }
                }
                Text("All Wi-Fi and mobile traffic, with or without the VPN", style = MaterialTheme.typography.bodySmall)
                val list = apps
                if (list == null) CircularProgressIndicator(Modifier.padding(32.dp))
                else LazyColumn {
                    if (list.isEmpty()) item { Text("No data recorded", Modifier.padding(vertical = 24.dp)) }
                    items(list) { a ->
                        ListItem(headlineContent = { Text(a.name) },
                            supportingContent = { Text("↓ ${size(a.down)}   ↑ ${size(a.up)}") },
                            trailingContent = { Text(size(a.down + a.up)) })
                    }
                }
            }
        }
    }
}
