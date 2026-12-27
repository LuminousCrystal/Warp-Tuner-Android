package io.wtune

import android.app.AppOpsManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.graphics.drawable.toBitmap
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

private class AppData(val name: String, val down: Long, val up: Long, val icon: ImageBitmap?)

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
    val known = pm.queryIntentActivities(launch, 0).associateBy { it.activityInfo.applicationInfo.uid }
    // A null key collects everything without a launcher icon.
    return totals.entries.groupBy { known[it.key] }
        .map { (app, list) -> AppData(app?.loadLabel(pm)?.toString() ?: "System and other apps",
            list.sumOf { it.value[0] }, list.sumOf { it.value[1] },
            app?.let { runCatching { it.loadIcon(pm).toBitmap(96, 96).asImageBitmap() }.getOrNull() }) }
        .sortedByDescending { it.down + it.up }
}

private fun size(bytes: Long) = when {
    bytes >= 1_000_000_000 -> "%.2f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1e6)
    else -> "%.0f KB".format(bytes / 1e3)
}

@Composable
private fun AppRow(a: AppData, share: Float) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceVariant).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (a.icon != null) Image(a.icon, null, Modifier.size(40.dp))
        else Icon(Icons.Rounded.Android, null, Modifier.size(40.dp), tint = c.primary)
        Column(Modifier.weight(1f).padding(start = 14.dp), Arrangement.spacedBy(4.dp)) {
            Row {
                Text(a.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(size(a.down + a.up), Modifier.padding(start = 8.dp), fontWeight = FontWeight.Bold)
            }
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(c.outlineVariant)) {
                Box(Modifier.fillMaxWidth(share.coerceIn(0.02f, 1f)).fillMaxHeight().background(c.primary, CircleShape))
            }
            Text("↓ ${size(a.down)}   ↑ ${size(a.up)}", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataUsageCard() {
    var open by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp).clickable { open = true }, RoundedCornerShape(22.dp)) {
        ListItem(headlineContent = { Text("Data usage") }, supportingContent = { Text("Download and upload per app") },
            leadingContent = { Icon(Icons.Rounded.DataUsage, null, tint = MaterialTheme.colorScheme.primary) },
            trailingContent = { Icon(Icons.Rounded.ChevronRight, null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent))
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
                else {
                    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp).clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer).padding(20.dp)) {
                        Text("Total", style = MaterialTheme.typography.labelLarge)
                        Text(size(list.sumOf { it.down + it.up }), style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Black)
                        Text("↓ ${size(list.sumOf { it.down })}     ↑ ${size(list.sumOf { it.up })}")
                    }
                    // Bars are relative to the heaviest app.
                    val most = list.maxOfOrNull { it.down + it.up }?.coerceAtLeast(1) ?: 1L
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                        if (list.isEmpty()) item { Text("No data recorded", Modifier.padding(vertical = 24.dp)) }
                        items(list) { AppRow(it, (it.down + it.up).toFloat() / most) }
                    }
                }
            }
        }
    }
}
