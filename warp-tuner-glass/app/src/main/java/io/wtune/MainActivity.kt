package io.wtune

import android.content.Intent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.util.LruCache
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.ui.draw.alpha
import org.json.JSONObject
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.saveable.rememberSaveable
import android.os.SystemClock
import java.net.URL
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import android.content.pm.ApplicationInfo
import androidx.compose.animation.*
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

private val pages = listOf(
    Triple("Appearance", Icons.Rounded.Palette, listOf("theme", "family", "variant", "wallpaper", "glass", "haptics")),
    Triple("Connection", Icons.Rounded.Link, listOf("auto", "lan", "failover", "rescan")),
    Triple("Network", Icons.Rounded.Language, listOf("dns", "mtu", "adblock")),
    Triple("Scanner", Icons.Rounded.Radar, listOf("count", "attempts", "concurrency", "timeout", "maxloss", "maxrtt", "ports", "targets")),
    Triple("Apps", Icons.Rounded.Apps, listOf("excluded", "include", "blocked", "firewall")),
    Triple("About", Icons.Rounded.Info, emptyList<String>()),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val (colors, dark) = scheme(isSystemInDarkTheme())
            LaunchedEffect(dark) {
                val bars = SystemBarStyle.auto(0, 0) { dark }
                enableEdgeToEdge(bars, bars)
            }
            val shapes = Shapes(small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(22.dp),
                large = RoundedCornerShape(28.dp), extraLarge = RoundedCornerShape(36.dp))
            MaterialTheme(colors, shapes) { Surface(Modifier.fillMaxSize(), color = colors.background) { Main() } }
        }
    }

    @Composable
    private fun Main() {
        val scope = rememberCoroutineScope()
        val pager = rememberPagerState { 3 }
        fun go(i: Int) { scope.launch { pager.animateScrollToPage(i) } }
        LaunchedEffect(pager.currentPage) { tick() }
        var busy by remember { mutableStateOf(false) }
        var connecting by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf("") }
        var results by remember { mutableStateOf(listOf<Result>()) }
        var pending by remember { mutableStateOf("") }
        val endpoint = str("endpoint")

        fun run(block: suspend () -> Unit) {
            if (busy) return
            busy = true
            scope.launch {
                try { block() } catch (e: Exception) { message = e.message ?: e.toString(); Diag.error(message) }
                busy = false
                connecting = false
            }
        }
        suspend fun find() {
            check(!Vpn.connected) { "Disconnect before scanning" }
            withContext(Dispatchers.IO) { Vpn.down() }
            results = withContext(Dispatchers.IO) { scan(Vpn.account()) { message = it } }
            message = "${results.size} endpoints found"
            save("candidates", results.joinToString(",") { it.endpoint })
            tick()
        }
        suspend fun attempt(e: String) = try {
            withContext(Dispatchers.IO) { Vpn.up(e) }
            true
        } catch (x: Exception) { message = x.message ?: x.toString(); Diag.error(message); false }
        // Tries the chosen endpoint first; with none, or if it fails from Home, scans for one.
        fun start(target: String) = run {
            connecting = true
            message = ""
            if (Vpn.connected) withContext(Dispatchers.IO) { Vpn.down() }
            var ok = target.isNotEmpty() && attempt(target)
            if (!ok && (target.isEmpty() || target == endpoint)) {
                find()
                for (r in results.take(3)) if (attempt(r.endpoint)) { ok = true; break }
                check(results.isNotEmpty()) { "No replies. UDP may be blocked." }
            }
            if (ok) { message = ""; rev++ }
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) start(pending) else { message = "VPN permission denied"; Diag.error(message) }
        }
        fun connect(target: String) {
            pending = target
            val ask = VpnService.prepare(this)
            if (ask == null) start(target) else permission.launch(ask)
        }
        LaunchedEffect(Unit) { if (flag("auto") && !Vpn.connected) connect(endpoint) }
        fun goHome() = go(0)

        val backdrop = rememberBackdropCapture()
        val glassOn = glassLevel() > 0
        val inset = if (glassOn) 84.dp else 0.dp
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            Box(if (glassOn) Modifier.fillMaxSize().backdropSource(backdrop).background(MaterialTheme.colorScheme.background)
     	        else Modifier.fillMaxSize().padding(bottom = 84.dp)) {
            HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                when (page) {
                    0 -> Box(Modifier.padding(bottom = inset)) {
                        Home(connecting, busy, message, endpoint, { go(1) }) {
                            tick()
                            if (Vpn.connected) run { withContext(Dispatchers.IO) { Vpn.down() }; message = "" } else connect(endpoint)
                        }
                    }
                    1 -> Column(Modifier.fillMaxSize().padding(16.dp)) {
                        var custom by rememberSaveable { mutableStateOf("") }
                        Text("Servers", style = MaterialTheme.typography.headlineMedium)
                        Text(if (Vpn.connected) "Disconnect to scan" else message.ifEmpty { "Lower latency and loss are better" })
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(custom, { custom = it }, Modifier.weight(1f), singleLine = true, label = { Text("Custom IP:port") })
                            TextButton({ connect(custom.trim()); goHome() }, enabled = !busy && custom.isNotBlank()) { Text("Connect") }
                        }
                        // The action panel floats over the list, with its own backdrop.
                        val list = rememberBackdropCapture()
                        var panel by remember { mutableStateOf(0.dp) }
                        val density = LocalDensity.current
                        Box(Modifier.weight(1f).padding(top = 8.dp)) {
                            LazyColumn((if (glassOn) Modifier.fillMaxSize().backdropSource(list).background(MaterialTheme.colorScheme.background)
        				else Modifier.fillMaxSize()),
                                contentPadding = PaddingValues(bottom = panel + inset + 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(results, key = { it.endpoint }) { r ->
                                    Group("", { Item(r.endpoint, "%.0f ms · jitter %.0f ms · loss %d%%".format(r.rtt, r.jitter, r.loss),
                                        Icons.Rounded.Dns, click = { connect(r.endpoint); goHome() }) })
                                }
                            }
                            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = inset)
                                .onSizeChanged { panel = with(density) { it.height.toDp() } }
                                .glass(list, RoundedCornerShape(32.dp)).padding(12.dp), Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton({ run {
                                    val tested = withContext(Dispatchers.IO) { Vpn.down(); soak(Vpn.account(), results.take(3)) { message = it } }
                                    results = tested + results.drop(3)
                                    save("candidates", results.joinToString(",") { it.endpoint })
                                    message = "Deep Test done. Ranked by sustained replies."
                                    tick()
                                } }, Modifier.fillMaxWidth(), enabled = !busy && !Vpn.connected && results.isNotEmpty()) { Text("Deep Test top 3") }
                                SpringButton(if (busy) "Working…" else "Scan", !busy && !Vpn.connected) { run { find() } }
                            }
                        }
                    }
                    else -> SettingsTab(busy, inset) {
                        run {
                            check(!Vpn.connected) { "Disconnect first" }
                            withContext(Dispatchers.IO) { Vpn.account(true) }
                            message = "New key registered"
                        }
                    }
                }
            }
            }
            Box(Modifier.align(Alignment.BottomCenter)) { Nav(pager.currentPage, backdrop) { go(it) } }
        }
    }

    @Composable
    private fun Nav(tab: Int, backdrop: BackdropCapture, go: (Int) -> Unit) {
        val items = listOf("Home" to Icons.Rounded.Home, "Servers" to Icons.Rounded.Dns, "Settings" to Icons.Rounded.Settings)
        val c = MaterialTheme.colorScheme
        BoxWithConstraints(Modifier.padding(20.dp, 8.dp).fillMaxWidth().height(68.dp)
            .glass(backdrop, CircleShape).border(1.dp, c.outlineVariant, CircleShape).padding(6.dp)) {
            // The active tab is wider so its label fits inside the glass.
            val k = glassLevel() / 2f
            val small = maxWidth / 4
            val wide = maxWidth - small * 2
            val start = small * tab
            var last by remember { mutableIntStateOf(tab) }
            val right = tab >= last
            SideEffect { if (last != tab) last = tab }
            // The leading edge moves faster than the trailing one, which stretches the pill.
            val fast = spring<Dp>(0.75f, 500f)
            val slow = spring<Dp>(0.8f, 180f)
            val l by animateDpAsState(start, if (right) slow else fast, label = "left")
            val r by animateDpAsState(start + wide, if (right) fast else slow, label = "right")
            val grow = if (r - l > wide + 4.dp) 1.08f else 1f
            val scale by animateFloatAsState(grow, label = "grow")
            val pill = Modifier.offset(x = l).width((r - l).coerceAtLeast(small)).fillMaxHeight()
                .scale(1f, if (k == 0f) 1f else scale).clip(CircleShape)
            // Plain Material indicator by default; a lit glass droplet when glass is on.
            Box(if (k == 0f) pill.background(c.secondaryContainer) else pill
                .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.22f * k),
                    0.45f to c.primary.copy(alpha = 0.16f), 1f to c.primary.copy(alpha = 0.3f)))
                .border(1.dp, Brush.verticalGradient(0f to Color.White.copy(alpha = 0.75f * k),
                    0.5f to Color.White.copy(alpha = 0.06f), 1f to Color.White.copy(alpha = 0.35f * k)), CircleShape))
            Row(Modifier.fillMaxSize()) {
                items.forEachIndexed { i, (name, icon) ->
                    val w by animateDpAsState(if (i == tab) wide else small, fast, label = "item")
                    Row(Modifier.width(w).fillMaxHeight().clip(CircleShape).clickable(remember { MutableInteractionSource() }, null) { go(i) },
                        Arrangement.Center, Alignment.CenterVertically) {
                        Icon(icon, name)
                        AnimatedVisibility(i == tab) { Text("  $name", maxLines = 1, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
    }

    @Composable
    private fun Home(connecting: Boolean, busy: Boolean, message: String, endpoint: String, servers: () -> Unit, toggle: () -> Unit) {
        val c = MaterialTheme.colorScheme
        val on = Vpn.connected && !connecting
        var stats by remember { mutableStateOf("") }
        var sheet by remember { mutableStateOf(false) }
        LaunchedEffect(on) {
            stats = ""
            // Stops polling while the app is in the background.
            if (on) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val s = withContext(Dispatchers.IO) { Vpn.backend.getStatistics(Vpn) }
                    stats = "↓ %.1f MB   ↑ %.1f MB".format(s.totalRx() / 1e6, s.totalTx() / 1e6)
                    delay(1000)
                }
            }
        }
        val state = if (connecting) 1 else if (on) 2 else 0
        val neutral = lerp(c.background, c.onBackground, 0.22f)
        val track by animateColorAsState(listOf(neutral, lerp(neutral, c.primary, 0.5f), c.primary)[state], tween(700), label = "track")
        val x by animateDpAsState(listOf(0.dp, 60.dp, 120.dp)[state], spring(0.7f, Spring.StiffnessLow), label = "knob")
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(24.dp))
            Box(Modifier.weight(1f), Alignment.Center) {
                Text("WARP Tuner", Modifier, c.primary, 40.sp, fontWeight = FontWeight.Black)
            }
            Box(Modifier.size(240.dp, 120.dp), Alignment.Center) {
                // The animation only exists while connecting, so an idle screen draws nothing.
                if (connecting) {
                    val ring by rememberInfiniteTransition(label = "ring").animateFloat(0f, 1f,
                        infiniteRepeatable(tween(1400)), label = "ring")
                    Box(Modifier.fillMaxSize().scale(1f + 0.15f * ring, 1f + 0.3f * ring)
                        .border(2.dp, c.primary.copy(alpha = 1f - ring), CircleShape))
                }
                Box(Modifier.fillMaxSize().clip(CircleShape).background(track)
                    .clickable(enabled = !busy, onClickLabel = if (on) "Disconnect" else "Connect", onClick = toggle).padding(10.dp)) {
                    val corner by animateIntAsState(if (connecting) 30 else 50, spring(0.5f, Spring.StiffnessLow), label = "corner")
                    Box(Modifier.offset(x = x).size(100.dp).background(Color.White.copy(alpha = if (glassLevel() == 0) 1f else 0.86f), RoundedCornerShape(corner))
                        .then(if (glassLevel() == 0) Modifier else Modifier.border(2.dp,
                            Brush.linearGradient(listOf(Color.White, Color.White.copy(alpha = 0.2f), Color.White)), RoundedCornerShape(corner))),
                        Alignment.Center) {
                        if (connecting) CircularProgressIndicator(color = c.primary)
                        else Icon(Icons.Rounded.PowerSettingsNew, null, Modifier.size(44.dp), tint = if (on) c.primary else Color.Gray)
                    }
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(28.dp))
                AnimatedContent(state, transitionSpec = {
                    (slideInVertically { it / 3 } + fadeIn(tween(350))) togetherWith fadeOut(tween(150))
                }, label = "status") { s ->
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(listOf("Disconnected", "Connecting", "You’re protected")[s],
                            style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black)
                        Text(listOf("Your internet is not private", "Finding a way in", "Your internet is now private")[s],
                            color = c.onSurfaceVariant)
                    }
                }
                Text(message.ifEmpty { stats }, Modifier.padding(8.dp), c.onSurfaceVariant)
                Spacer(Modifier.height(72.dp))
                Group("", { Item("Active endpoint", endpoint.ifEmpty { "Chosen automatically" }, Icons.Rounded.Dns, click = { sheet = true }) })
                if (sheet) StatsSheet(on, { sheet = false }) { sheet = false; servers() }
            }
            Text("Independent tool · Not affiliated with Cloudflare", Modifier.padding(vertical = 4.dp),
                c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        }
    }

    @Composable
    private fun Group(header: String, vararg rows: @Composable () -> Unit) {
        val c = MaterialTheme.colorScheme
        if (header.isNotEmpty()) Text(header, Modifier.padding(12.dp, 20.dp, 12.dp, 8.dp), c.primary,
            style = MaterialTheme.typography.labelLarge)
        // Connected shapes: large outer corners, small inner ones, a thin gap between rows.
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp)) {
            rows.forEachIndexed { i, row ->
                val top = if (i == 0) 26.dp else 6.dp
                val bottom = if (i == rows.lastIndex) 26.dp else 6.dp
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom))
                    .background(c.surfaceVariant).padding(vertical = 4.dp)) { row() }
            }
        }
    }

    @Composable
    private fun Item(title: String, note: String = "", icon: ImageVector, info: String = "",
                     click: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
                     leading: (@Composable () -> Unit)? = null) {
        var help by remember { mutableStateOf(false) }
        if (help) AlertDialog({ help = false }, title = { Text(title) }, text = { Text(info) },
            confirmButton = { TextButton({ help = false }) { Text("OK") } })
        ListItem(
            modifier = if (click != null) Modifier.clickable(onClick = click) else Modifier,
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = leading ?: { Icon(icon, null) },
            headlineContent = { Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f, false))
                if (info.isNotEmpty()) IconButton({ help = true }, Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Info, "About $title", Modifier.size(18.dp))
                }
            } },
            supportingContent = if (note.isEmpty()) null else ({ Text(note) }),
            trailingContent = trailing ?: click?.let { { Icon(Icons.Rounded.ChevronRight, null) } })
    }

    @Composable
    private fun Switched(title: String, note: String, key: String, icon: ImageVector, info: String = "") =
        Item(title, note, icon, info, trailing = { Switch(flag(key), { save(key, it) }) })

    @Composable
    private fun Number(title: String, key: String, default: Int, range: IntRange, icon: ImageVector, info: String) {
        val saved = int(key, default)
        var v by remember(saved) { mutableStateOf(saved) }
        Column {
            Item(title, "", icon, info, trailing = { Text("$v") })
            Slider(v.toFloat(), { v = it.toInt() }, Modifier.padding(start = 56.dp, end = 16.dp), onValueChangeFinished = { save(key, v) },
                valueRange = range.first.toFloat()..range.last.toFloat())
        }
    }

    @Composable
    private fun Field(title: String, key: String, default: String, icon: ImageVector, info: String) {
        Column {
            Item(title, "", icon, info)
            OutlinedTextField(str(key, default), { save(key, it) },
                Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp, bottom = 12.dp), singleLine = true)
        }
    }

    @Composable
    private fun SettingsTab(busy: Boolean, inset: Dp, newKey: () -> Unit) {
        var page by rememberSaveable { mutableStateOf(-1) }
        BackHandler(page >= 0) { page = -1 }
        AnimatedContent(page, transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            (slideInHorizontally { dir * it / 5 } + fadeIn(tween(250))) togetherWith fadeOut(tween(120))
        }, label = "settings") { p ->
            if (p < 0) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = inset)) {
                Text("Settings", Modifier.padding(8.dp), style = MaterialTheme.typography.headlineMedium)
                val notes = listOf("Theme and colour palettes", "Startup, LAN, kill switch", "DNS and MTU", "How endpoints are found", if (Build.VERSION.SDK_INT >= 29) "Split tunnelling and app blocking" else "Split tunnelling", "Source, donations, diagnostics")
                @Composable fun row(i: Int) = Item(pages[i].first, notes[i], pages[i].second, click = { page = i })
                Group("General", { row(0) }, { row(1) })
                Group("Advanced", { row(2) }, { row(3) }, { row(4) })
                Group("Project", { row(5) })
            } else SettingsPage(p, busy, inset, newKey) { page = -1 }
        }
    }

    @Composable
    private fun SettingsPage(page: Int, busy: Boolean, inset: Dp, newKey: () -> Unit, back: () -> Unit) {
        var confirm by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf("") }
        var system by remember { mutableStateOf(false) }
        var onlyBlocked by remember { mutableStateOf(false) }
        val (name, _, keys) = pages[page]
        if (confirm) AlertDialog({ confirm = false },
            title = { Text("Reset $name?") }, text = { Text("Only the $name settings go back to default.") },
            confirmButton = { TextButton({
                Vpn.prefs.edit().apply { keys.forEach { remove(it) } }.apply()
                rev++
                Vpn.applyFirewall()
                confirm = false
            }) { Text("Reset") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
        val apps by produceState(emptyList<Triple<String, String, Boolean>>(), page) {
            if (page == 4) value = withContext(Dispatchers.IO) {
            val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            packageManager.queryIntentActivities(launch, 0)
                .map { Triple(it.loadLabel(packageManager).toString(), it.activityInfo.packageName,
                    it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0) }
                .filter { it.second != packageName }.distinctBy { it.second }.sortedBy { it.first.lowercase() }
            }
        }
        val blockedSet = rev.let { Vpn.prefs.getStringSet("blocked", emptySet())!!.toSet() }
        val shown = apps.filter { (if (onlyBlocked) it.second in blockedSet else it.third == system) && (it.first.contains(query, true) || it.second.contains(query, true)) }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = inset)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(back) { Icon(Icons.Rounded.ArrowBack, "Back") }
                    Text(name, style = MaterialTheme.typography.headlineSmall)
                }
                when (page) {
                    0 -> Appearance()
                    1 -> {
                        Group("Behaviour",
                            { Switched("Connect on launch", "When the app opens", "auto", Icons.Rounded.PlayArrow) },
                            { Switched("Allow LAN access", "Reach local devices", "lan", Icons.Rounded.Lan,
                                "Keeps private network addresses, such as printers and your router, outside the tunnel.") })
                        val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
                        Group("Failover",
                            { Item("Background failover", "Watch the tunnel and recover it", Icons.Rounded.Autorenew,
                                "Checks the tunnel every 30 s (2 min on Battery Saver or metered data). After 3 failures it reconnects, at most once per 5 minutes. Traffic is not protected while switching. Android's block-without-VPN setting stops the recovery scan from working.",
                                trailing = { Switch(flag("failover"), {
                                    save("failover", it)
                                    if (it && Build.VERSION.SDK_INT >= 33) notify.launch("android.permission.POST_NOTIFICATIONS")
                                    Monitor.sync(this@MainActivity)
                                }) }) },
                            { Item("Rescan on failure", "Off switches to the next scanned server", Icons.Rounded.Radar,
                                trailing = { Switch(flag("rescan"), { save("rescan", it) }) }) })
                        Group("Protection",
                            { Item("Kill switch and always-on", "Android VPN settings", Icons.Rounded.Lock,
                                "Android can restart the VPN and block traffic when it is off.",
                                { startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }) },
                            { Item("Register new key", "Disconnect first", Icons.Rounded.Key,
                                "Creates a new WARP account and replaces the saved key.",
                                if (!busy && !Vpn.connected) newKey else null) })
                        ExportConfig()
                    }
                    2 -> Group("Tunnel",
                        { DnsSetting() },
                        { Switched("Block ads and trackers", "Uses AdGuard DNS. Reconnect to apply.", "adblock", Icons.Rounded.Block,
                            "Stops known ad and tracker domains from resolving while the VPN is on. AdGuard can see which domains you look up. Some apps or sites may break.") },
                        { Number("MTU", "mtu", 1280, 1280..1500, Icons.Rounded.Straighten, "WireGuard interface MTU: the largest packet sent through the tunnel.") })
                    3 -> {
                        Presets()
                        Group("Sampling",
                            { Number("IPs to sample", "count", 40, 10..150, Icons.Rounded.Radar, "Number of WARP anycast IPs to sample.") },
                            { Field("UDP ports", "ports", "", Icons.Rounded.Numbers, "Comma-separated UDP ports. Empty uses the defaults.") },
                            { Field("Targets", "targets", "", Icons.Rounded.MyLocation, "Comma-separated IP, IP:PORT or x.x.x.0/24 list.") })
                        Group("Probing",
                            { Number("Attempts", "attempts", 6, 1..10, Icons.Rounded.Repeat, "Handshake probes per IP:PORT when retesting replies.") },
                            { Number("Concurrency", "concurrency", 48, 8..150, Icons.Rounded.Bolt, "Concurrent UDP probes.") },
                            { Number("Timeout, ms", "timeout", 1200, 300..3000, Icons.Rounded.Timer, "How long to wait for each handshake reply.") })
                        Group("Filters",
                            { Number("Max loss, %", "maxloss", 100, 0..100, Icons.Rounded.FilterAlt, "Highest handshake loss allowed.") },
                            { Number("Max latency, ms", "maxrtt", 1000, 100..1000, Icons.Rounded.Speed, "Highest handshake round-trip time allowed.") })
                    }
                    5 -> About()
                    else -> {
                        DataUsageCard()
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text("Search apps") }, shape = CircleShape)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!system && !onlyBlocked, { system = false; onlyBlocked = false }, { Text("User") })
                            FilterChip(system && !onlyBlocked, { system = true; onlyBlocked = false }, { Text("System") })
                            FilterChip(onlyBlocked, { onlyBlocked = true }, { Text("Blocked") }, enabled = flag("firewall"))
                        }
                        if (Build.VERSION.SDK_INT >= 29) Group("Firewall", {
                            Item("App blocking", "Cut internet for blocked apps while connected", Icons.Rounded.Block,
                                "Apps marked Blocked get no TCP or UDP connections while WARP is on. Apps sharing a system ID are blocked together.",
                                trailing = { Switch(flag("firewall"), { save("firewall", it); if (!it) onlyBlocked = false; Vpn.applyFirewall() }) })
                        })
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!flag("include"), { save("include", false) }, { Text("All apps use WARP") })
                            FilterChip(flag("include"), { save("include", true) }, { Text("Only chosen apps") })
                        }
                        Text("Reconnect after changing WARP or Bypass.", Modifier.padding(vertical = 8.dp))
                    }
                }
            }
            if (page == 4) items(shown, key = { it.second }) { (label, pkg, _) -> AppChoice(label, pkg) }
            item {
                if (page != 5) TextButton({ confirm = true }, Modifier.padding(vertical = 16.dp)) {
                    Icon(Icons.Rounded.RestartAlt, null)
                    Text(" Reset to default")
                }
            }
        }
    }

    @Composable
    private fun Presets() {
        val keys = listOf("count", "attempts", "concurrency", "timeout", "maxloss", "maxrtt")
        // Values are in the same order as the keys.
        val presets = listOf("Data saver" to listOf(10, 2, 16, 1200, 100, 1000), "Fast" to listOf(20, 3, 48, 1000, 100, 1000),
            "Balanced" to listOf(40, 6, 48, 1200, 100, 1000), "Thorough" to listOf(100, 8, 48, 1500, 50, 1000),
            "Gentle" to listOf(30, 5, 16, 2000, 100, 1000))
        val balanced = presets[2].second
        val current = keys.mapIndexed { i, k -> int(k, balanced[i]) }
        val active = presets.firstOrNull { it.second == current }?.first
        Group("Preset · ${active ?: "Custom"}", {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp), Arrangement.spacedBy(8.dp)) {
                presets.forEach { (name, values) ->
                    FilterChip(active == name, { keys.forEachIndexed { i, k -> save(k, values[i]) } }, { Text(name) })
                }
            }
        })
    }

    /** Greyed out while AdGuard manages DNS. The saved custom servers are kept. */
    @Composable
    private fun DnsSetting() {
        var explain by remember { mutableStateOf(false) }
        if (!flag("adblock")) {
            Field("DNS servers", "dns", "1.1.1.1, 1.0.0.1", Icons.Rounded.Language, "Servers that turn site names into addresses, comma separated.")
            return
        }
        Box(Modifier.alpha(0.45f).clickable { explain = true }) {
            Item("DNS servers", "Managed by AdGuard", Icons.Rounded.Language)
        }
        if (explain) AlertDialog({ explain = false }, title = { Text("DNS is managed by AdGuard") },
            text = { Text("To use your own DNS servers, turn off Block ads and trackers.") },
            confirmButton = { TextButton({ explain = false }) { Text("OK") } })
    }

    @Composable
    private fun ExportConfig() {
        var warn by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            if (uri != null) scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = Vpn.exportConfig()
                        contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                    }
                }
                report("Config saved") { result.getOrThrow() }
            }
        }
        val ready = str("endpoint").isNotEmpty()
        Group("Use in other apps", {
            Item("Export WireGuard config", if (ready) "For RethinkDNS and other WireGuard clients" else "Connect once first",
                Icons.Rounded.VpnKey, click = if (ready) ({ warn = true }) else null)
        })
        if (warn) AlertDialog({ warn = false }, title = { Text("This file contains your private key") },
            text = { Text("Anyone with it can use your WARP account. Don't share or post it. Don't connect with it while WARP Tuner is connected. The other app won't receive endpoint updates from failover.") },
            confirmButton = { TextButton({ warn = false; save.launch("warp-tuner.conf") }) { Text("Choose where to save") } },
            dismissButton = { TextButton({ warn = false }) { Text("Cancel") } })
    }

    private fun tick() {
        if (flag("haptics", true)) window.decorView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private val icons = LruCache<String, ImageBitmap>(150)

    @Composable
    private fun AppIcon(pkg: String) {
        val bitmap by produceState<ImageBitmap?>(icons.get(pkg), pkg) {
            if (value == null) value = withContext(Dispatchers.IO) {
                runCatching { packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
            }?.also { icons.put(pkg, it) }
        }
        bitmap?.let { Image(it, null, Modifier.size(36.dp)) } ?: Icon(Icons.Rounded.Android, null, Modifier.size(36.dp))
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("WARP Tuner", text))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }

    /** The latest release tag if it is newer than [current]; null when up to date, offline or rate-limited. */
    private suspend fun newerRelease(current: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL("https://api.github.com/repos/LuminousCrystal/Warp-Tuner-Android/releases/latest").openConnection()
            c.connectTimeout = 5000
            c.readTimeout = 5000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            val tag = JSONObject(c.getInputStream().bufferedReader().use { it.readText() }).getString("tag_name")
            // Compare numerically so that 1.10.0 is newer than 1.9.0, and 1.0 equals v1.0.0.
            fun parts(v: String) = Regex("""^v?(\d+(?:\.\d+)*)$""").find(v)!!.groupValues[1].split(".").map { it.toInt() }
            val new = parts(tag)
            val old = parts(current)
            val difference = (0 until maxOf(new.size, old.size))
                .map { new.getOrElse(it) { 0 } - old.getOrElse(it) { 0 } }.firstOrNull { it != 0 } ?: 0
            tag.takeIf { difference > 0 }
        }.getOrNull()
    }

    @Composable
    private fun About() {
        val version = remember { packageManager.getPackageInfo(packageName, 0).versionName ?: "" }
        val latest by produceState<String?>(null) { value = newerRelease(version) }
        val repo = "https://github.com/LuminousCrystal/Warp-Tuner-Android"
        var support by rememberSaveable { mutableStateOf(false) }
        if (support) {
            BackHandler { support = false }
            TextButton({ support = false }) { Text("‹ About") }
            Text("Support the project", Modifier.padding(12.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Group("Free", { Item("Star on GitHub", "Helps others find the project", Icons.Rounded.Star,
                click = { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repo))) }) })
            Text("Donate · tap to copy", Modifier.padding(12.dp, 20.dp, 12.dp, 4.dp))
        Coin("Monero · XMR", "Recommended", R.drawable.coin_xmr,
            "843Xpw7T8b9eTaQCcs3TL9LdPtL85NWjhaXAjA5Ndxmt7B6aMTH8vGbXH6GGikXEN12dhCUS2oDs9bDJbGqefvYCMZdFm9p")
        Coin("Bitcoin · BTC", "Silent payment", R.drawable.coin_btc,
            "sp1qqdh23ktasdl9txh5d6c8xpgsxm3zqr3jjgtpg924nu3xk8wdjwz7yqa97jk5nkskjg0j5k2e2d70nysdrw6p6v9k0v4dj0lqfyvtrnzdmgwkcmc5")
        Coin("Litecoin · LTC", "Private (MWEB)", R.drawable.coin_ltc,
            "ltcmweb1qqd2r0unwkdpvgktsjkq796waf0w4yjk7hxjkthcqgket3qdcxp7gvq5lzsar8syf3yysnk07vka7na50ta7c7cf6gnlf6mkhg9klfxvf3c3qtarz")
            return
        }
        var preview by remember { mutableStateOf(false) }
        val c = MaterialTheme.colorScheme
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(c.primaryContainer).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(72.dp))
            Text("WARP Tuner", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
            Text("Version $version")
            if (latest != null) TextButton({ startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$repo/releases/latest"))) }) {
                Text("Update available: $latest")
            }
            Text("Independent tool · Not affiliated with Cloudflare", style = MaterialTheme.typography.labelMedium)
        }
        Group("Project",
            { Item("Source code", "LuminousCrystal/Warp-Tuner-Android", Icons.Rounded.Code, click = { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repo))) }) },
            { Item("Copy diagnostics", "Preview before copying", Icons.Rounded.BugReport, click = { preview = true }) })
        if (preview) DiagnosticsDialog { preview = false }
        val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) report("Exported") { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Backup.export().toByteArray()) } }
        }
        val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) report("Imported") {
                Backup.import(contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
                rev++
                Monitor.sync(this)
            }
        }
        Group("Backup",
            { Item("Export settings", "Preferences and servers, no keys", Icons.Rounded.Upload, click = { export.launch("warp-tuner.json") }) },
            { Item("Import settings", "Changes apply on the next connect", Icons.Rounded.Download, click = { restore.launch(arrayOf("*/*")) }) })
        Spacer(Modifier.height(16.dp))
        Group("Support", { Item("Support the project", "Star or donate", Icons.Rounded.Favorite, click = { support = true }) })
    }

    @Composable
    private fun DiagnosticsDialog(close: () -> Unit) {
        var custom by remember { mutableStateOf(false) }
        val text = remember(custom) { Diag.report(custom) }
        AlertDialog(close, title = { Text("Diagnostics preview") },
            text = {
                Column {
                    Text("Check this before posting it publicly.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(custom, { custom = it })
                        Text("Include custom DNS and addresses")
                    }
                    Text(text, Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton({ copy(text); close() }) { Text("Copy") } },
            dismissButton = { TextButton(close) { Text("Cancel") } })
    }

    private fun report(done: String, block: () -> Unit) {
        val text = runCatching(block).fold({ done }, { "Failed: ${it.message}" })
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun StatsSheet(on: Boolean, close: () -> Unit, change: () -> Unit) {
        var speed by remember { mutableStateOf("—") }
        var ping by remember { mutableStateOf("—") }
        var time by remember { mutableStateOf("—") }
        LaunchedEffect(on) {
            if (!on) return@LaunchedEffect
            var old = withContext(Dispatchers.IO) { Vpn.backend.getStatistics(Vpn) }
            while (true) {
                delay(1000)
                val now = withContext(Dispatchers.IO) { Vpn.backend.getStatistics(Vpn) }
                speed = "↓ %.0f KB/s   ↑ %.0f KB/s".format((now.totalRx() - old.totalRx()) / 1e3, (now.totalTx() - old.totalTx()) / 1e3)
                old = now
                val s = (SystemClock.elapsedRealtime() - Vpn.since) / 1000
                time = "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
            }
        }
        LaunchedEffect(on) { if (on) { ping = "Measuring…"; ping = withContext(Dispatchers.IO) { tunnelPing() } } }
        ModalBottomSheet(close) {
            Column(Modifier.padding(16.dp, 0.dp, 16.dp, 32.dp), Arrangement.spacedBy(12.dp)) {
                Group(str("endpoint", "No endpoint yet"),
                    { Item("Latency through tunnel", ping, Icons.Rounded.Speed) },
                    { Item("Throughput", speed, Icons.Rounded.SwapVert) },
                    { Item("Time connected", time, Icons.Rounded.Timer) },
                    { Item("Last failover", str("lastFailover", "None"), Icons.Rounded.Autorenew) })
                Button(change, Modifier.fillMaxWidth()) { Text("Change server") }
            }
        }
    }

    /** HTTPS round trips through the tunnel. A second WireGuard handshake would disturb the live session. */
    private fun tunnelPing(): String {
        fun once(): Double? = runCatching {
            val start = System.nanoTime()
            val c = URL("https://1.1.1.1/cdn-cgi/trace").openConnection()
            c.connectTimeout = 3000
            c.readTimeout = 3000
            c.getInputStream().use { it.readBytes() }
            (System.nanoTime() - start) / 1e6
        }.getOrNull()
        once() // Warm up the connection so TLS setup is not counted.
        val times = (1..8).mapNotNull { once() }
        if (times.isEmpty()) return "No replies"
        val jitter = times.zipWithNext { a, b -> kotlin.math.abs(a - b) }.ifEmpty { listOf(0.0) }.average()
        return "%.0f ms · jitter %.0f ms · %d%% failed".format(times.average(), jitter, (8 - times.size) * 100 / 8)
    }

    @Composable
    private fun Coin(name: String, tag: String, logo: Int, address: String) {
        val c = MaterialTheme.colorScheme
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(22.dp)).background(c.surfaceVariant)
            .clickable { copy(address) }.padding(16.dp), Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(logo), null, Modifier.size(40.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(name, fontWeight = FontWeight.SemiBold)
                    Text(tag, color = c.primary, style = MaterialTheme.typography.labelMedium)
                }
                Icon(Icons.Rounded.ContentCopy, "Copy")
            }
            Text(address.take(16) + "…" + address.takeLast(10), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
    }

    @Composable
    private fun AppChoice(label: String, pkg: String) {
        val chosen = rev.let { Vpn.prefs.getStringSet("excluded", emptySet())!!.toSet() }
        val blocked = rev.let { Vpn.prefs.getStringSet("blocked", emptySet())!!.toSet() }
        val include = flag("include")
        // 0 = WARP, 1 = Bypass, 2 = Blocked. The chosen set means "use WARP" in only-chosen mode.
        val state = if (pkg in blocked) 2 else if ((pkg in chosen) != include) 1 else 0
        fun choose(next: Int) {
            val selected = next != 2 && (next == 0) == include
            Vpn.prefs.edit()
                .putStringSet("excluded", if (selected) chosen + pkg else chosen - pkg)
                .putStringSet("blocked", if (next == 2) blocked + pkg else blocked - pkg).apply()
            rev++
            Vpn.applyFirewall()
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg)
                Text(label, Modifier.padding(start = 12.dp), fontWeight = FontWeight.SemiBold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(state == 0, { choose(0) }, { Text("WARP") })
                FilterChip(state == 1, { choose(1) }, { Text("Bypass") })
                if (Build.VERSION.SDK_INT >= 29) FilterChip(state == 2, { choose(2) }, { Text("Blocked") }, enabled = flag("firewall"))
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Appearance() {
        Group("Display",
            { Item("Theme mode", "", Icons.Rounded.Contrast, trailing = {
                SingleChoiceSegmentedButtonRow(Modifier.width(150.dp)) {
                    listOf(Icons.Rounded.BrightnessAuto to "System", Icons.Rounded.LightMode to "Light", Icons.Rounded.DarkMode to "Dark")
                        .forEachIndexed { i, (icon, label) ->
                            SegmentedButton(int("variant", -1) < 0 && int("theme", 0) == i, { save("variant", -1); save("theme", i) },
                                SegmentedButtonDefaults.itemShape(i, 3), icon = {}) { Icon(icon, label) }
                        }
                }
            }) },
            { Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text("Glass")
                listOf("Off", "Subtle", "Full").forEachIndexed { i, n -> FilterChip(int("glass", 0) == i, { save("glass", i) }, { Text(n) }) }
            } },
            { Item("Haptic feedback", "", Icons.Rounded.Vibration, trailing = { Switch(flag("haptics", true), { save("haptics", it) }) }) })
        Group("Material You", {
            var open by remember { mutableStateOf(false) }
            val style = int("wallpaper", 0)
            Box {
                Item("Wallpaper colours", styles.getOrNull(style - 1)?.first ?: "Off", Icons.Rounded.AutoAwesome,
                    click = { open = true }, trailing = { Icon(if (style > 0) Icons.Rounded.Check else Icons.Rounded.ExpandMore, null) })
                DropdownMenu(open, { open = false }) {
                    (listOf("Off") + styles.map { it.first }).forEachIndexed { i, name ->
                        DropdownMenuItem({ Text(name) }, { save("variant", -1); save("wallpaper", i); open = false })
                    }
                }
            }
        })
        val rows = families.mapIndexed<Family, @Composable () -> Unit> { i, f -> {
            var open by remember { mutableStateOf(false) }
            val selected = int("wallpaper", 0) == 0 && int("family", 0) == i
            val choice = if (selected) int("variant", -1) else -1
            val dot = f.variants.getOrNull(choice) ?: f.variants[f.dark]
            Box {
                Item(f.name, if (!selected) "" else f.variants.getOrNull(choice)?.name ?: "Auto",
                    Icons.Rounded.Palette, click = { open = true }, trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(20.dp).background(Color(dot.accent), CircleShape))
                            Icon(if (selected) Icons.Rounded.Check else Icons.Rounded.ExpandMore, null)
                        }
                    })
                DropdownMenu(open, { open = false }) {
                    (listOf("Auto (follows mode)") + f.variants.map { it.name }).forEachIndexed { n, label ->
                        DropdownMenuItem({ Text(label) }, { save("wallpaper", 0); save("family", i); save("variant", n - 1); open = false })
                    }
                }
            }
        } }
        Group("Palette", *rows.toTypedArray())
    }
}
