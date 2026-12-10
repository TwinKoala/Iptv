package com.example.iptv

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Design at 1920x1080: 1dp = 1 design px on any TV resolution.
        val density = resources.displayMetrics.widthPixels / 1920f
        coil.Coil.setImageLoader(coil.ImageLoader.Builder(this).memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(0.12).build() }.build())
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(density, 1f)) {
                MaterialTheme(colorScheme = darkColorScheme(primary = Color.White)) {
                    CompositionLocalProvider(LocalContentColor provides Color.White) { App() }
                }
            }
        }
    }
}

private enum class Top { HOME, SEARCH, SETTINGS, DETAIL, SERIES, VOD, LIVE, HOLD }

@Composable
fun App() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE) }
    val cfg = remember { Cfg(prefs) }
    val dir = ctx.noBackupFilesDir
    val favs = remember { Favs(prefs) }
    val scope = rememberCoroutineScope()

    var creds by remember { mutableStateOf<Creds?>(null) }
    var loggingIn by remember { mutableStateOf(false) }
    var loginErr by remember { mutableStateOf<String?>(null) }
    var starting by remember { mutableStateOf(prefs.getString("server", null) != null) }
    var loginStatus by remember { mutableStateOf<String?>(null) }
    var loginProgress by remember { mutableFloatStateOf(0f) }
    val data = remember { mutableStateMapOf<Kind, List<Media>>() }
    val errs = remember { mutableStateMapOf<Kind, String>() }
    val epg = remember { mutableStateMapOf<String, List<Prog>>() }
    val epgAt = remember { HashMap<String, Long>() }
    var recent by remember { mutableStateOf((prefs.getString("recent", "") ?: "").split("\n").filter { it.isNotBlank() }) }

    var search by remember { mutableStateOf<Kind?>(null) }
    var searching by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Media?>(null) }
    var series by remember { mutableStateOf<Media?>(null) }
    var vod by remember { mutableStateOf<Pair<List<PlayItem>, Int>?>(null) }
    var live by remember { mutableStateOf<Pair<List<Media>, Int>?>(null) }
    var hold by remember { mutableStateOf<Media?>(null) }

    val now by produceState(System.currentTimeMillis()) { while (true) { delay(20_000); value = System.currentTimeMillis() } }

    var online by remember { mutableStateOf(true) }
    DisposableEffect(Unit) {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { online = true }
            override fun onLost(network: Network) { online = false }
        }
        try { cm.registerDefaultNetworkCallback(cb); online = cm.activeNetwork != null } catch (_: Exception) {}
        onDispose { try { cm.unregisterNetworkCallback(cb) } catch (_: Exception) {} }
    }

    val pending = remember { mutableStateListOf<Kind>() }
    var syncTotal by remember { mutableIntStateOf(0) }
    var lastSync by remember { mutableLongStateOf(0L) }
    var showDone by remember { mutableStateOf(false) }
    LaunchedEffect(pending.isEmpty()) {
        if (pending.isEmpty() && syncTotal > 0) { lastSync = System.currentTimeMillis(); showDone = true; delay(2000); showDone = false }
    }
    fun load(c: Creds, k: Kind) {
        errs.remove(k)
        if (k !in pending) pending.add(k)
        scope.launch {
            try {
                val l = withContext(Dispatchers.IO) { Repo.fetch(c, k) }
                data[k] = l
                withContext(Dispatchers.IO) { Cache.save(dir, c, k, l) }
                prefs.edit().putLong("synced_" + Cache.key(c), System.currentTimeMillis()).apply()
            }
            catch (e: OutOfMemoryError) { errs[k] = "This list is too large for this device to load." }
            catch (e: Exception) { errs[k] = e.message ?: "Couldn\u2019t load." }
            finally { pending.remove(k) }
        }
    }
    fun syncAll(c: Creds) { Repo.clearCache(); syncTotal = 3; Kind.values().forEach { load(c, it) } }
    /** Quietly refreshes the lists when they are old. Never runs while a stream is playing. */
    fun silentRefresh(c: Creds) {
        scope.launch {
            delay(15_000)
            for (k in Kind.values()) {
                while (creds == c && (live != null || vod != null)) delay(5_000)
                if (creds != c) return@launch
                try {
                    val l = withContext(Dispatchers.IO) { Repo.fetch(c, k) }
                    if (creds != c) return@launch
                    data[k] = l
                    withContext(Dispatchers.IO) { Cache.save(dir, c, k, l) }
                } catch (_: Throwable) {}
            }
            lastSync = System.currentTimeMillis()
            prefs.edit().putLong("synced_" + Cache.key(c), lastSync).apply()
        }
    }
    fun login(c0: Creds, restoreSaved: Boolean = false) {
        loggingIn = true; loginErr = null; loginStatus = "Checking your account\u2026"; loginProgress = 0.15f
        scope.launch {
            try {
                // Keep existing saved accounts on their original mode and cache key.
                // New M3U logins may opt into the provider API if the same host accepts them.
                var alreadyVerified = false
                val c = if (restoreSaved) c0 else withContext(Dispatchers.IO) {
                    val candidate = Repo.normalize(c0)
                    if (candidate == c0) c0 else try {
                        Repo.verify(candidate)
                        alreadyVerified = true
                        candidate
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { c0 }
                }
                val cachedLive = if (restoreSaved) withContext(Dispatchers.IO) { Cache.load(dir, c, Kind.LIVE) } else null
                if (cachedLive != null) {
                    // Synced before: open straight away, no progress bar.
                    data[Kind.LIVE] = cachedLive
                    prefs.edit().putString("server", c.server).putString("user", c.user).putString("pass", c.pass).apply()
                    lastSync = prefs.getLong("synced_" + Cache.key(c), 0L)
                    creds = c
                    launch(Dispatchers.IO) { try { Repo.verify(c) } catch (_: Throwable) {} }
                    for (k in listOf(Kind.MOVIE, Kind.SERIES)) {
                        val cl = withContext(Dispatchers.IO) { Cache.load(dir, c, k) }
                        if (cl != null) data[k] = cl else { syncTotal = 3; load(c, k) }
                    }
                    if (System.currentTimeMillis() - lastSync > 24 * 3600_000L) silentRefresh(c)
                } else {
                    if (!alreadyVerified) withContext(Dispatchers.IO) { Repo.verify(c) }
                    loginStatus = "Loading channels\u2026"; loginProgress = 0.55f
                    val l = withContext(Dispatchers.IO) { Repo.fetch(c, Kind.LIVE) }
                    data[Kind.LIVE] = l
                    withContext(Dispatchers.IO) { Cache.save(dir, c, Kind.LIVE, l) }
                    prefs.edit().putString("server", c.server).putString("user", c.user).putString("pass", c.pass).apply()
                    loginProgress = 1f; creds = c; syncTotal = 3
                    load(c, Kind.MOVIE); load(c, Kind.SERIES)
                }
            } catch (e: OutOfMemoryError) {
                loginErr = "This playlist is very large and ran out of memory. Try again, or sign in with username and password instead of an M3U link."
            } catch (e: Exception) { loginErr = e.message ?: "Couldn\u2019t sign in." }
            loggingIn = false; starting = false
        }
    }
    LaunchedEffect(Unit) {
        val s = prefs.getString("server", null)
        if (s != null) login(Creds(s, prefs.getString("user", "") ?: "", prefs.getString("pass", "") ?: ""), restoreSaved = true)
    }
    LaunchedEffect(creds) { SyncWorker.schedule(ctx, creds != null && cfg.dailySync) }
    LaunchedEffect(online) { val c = creds; if (online && c != null) Kind.values().filter { it in errs }.forEach { load(c, it) } }

    fun needEpg(items: List<Media>) {
        items.filter { !it.id.startsWith("x") && epg[it.id] == null }.forEach { epg[it.id] = emptyList() }
        val c = creds ?: return
        val t = System.currentTimeMillis()
        val todo = items.filter { it.id.startsWith("x") && (epg[it.id] == null || t - (epgAt[it.id] ?: 0L) > 600_000L) }
            .filter { epgAt[it.id] == null || t - (epgAt[it.id] ?: 0L) > 60_000L }.distinctBy { it.id }
        if (todo.isEmpty()) return
        todo.forEach { epgAt[it.id] = t }
        scope.launch(Dispatchers.IO) {
            todo.chunked(4).forEach { batch ->
                batch.map { m -> async { m.id to (try { Repo.epg(c, m.id.drop(1)) } catch (e: Exception) { emptyList<Prog>() }) } }
                    .awaitAll().forEach { (id, l) -> epg[id] = l }
            }
        }
    }
    fun recordRecent(m: Media) {
        recent = (listOf(m.id) + recent.filter { it != m.id }).take(14)
        prefs.edit().putString("recent", recent.joinToString("\n")).apply()
    }
    val recents = remember(recent, data[Kind.LIVE], data[Kind.MOVIE], data[Kind.SERIES]) {
        val all = data.values.flatten()
        recent.mapNotNull { id -> all.firstOrNull { it.id == id } }
    }
    fun playLive(m: Media) {
        val l = data[Kind.LIVE].orEmpty().let { if (cfg.sortName) it.sortedBy { x -> x.name } else it }
        recordRecent(m); live = l to l.indexOfFirst { it.id == m.id }.coerceAtLeast(0)
    }
    fun openItem(m: Media) {
        recordRecent(m)
        when {
            m.kind == Kind.SERIES && m.url.isBlank() -> series = m
            m.kind == Kind.MOVIE -> detail = m
            else -> vod = listOf(PlayItem(m.name, m.url, false, false)) to 0
        }
    }

    val c = creds
    val top = when {
        hold != null -> Top.HOLD; live != null -> Top.LIVE; vod != null -> Top.VOD; series != null -> Top.SERIES
        detail != null -> Top.DETAIL; settings -> Top.SETTINGS; searching -> Top.SEARCH; else -> Top.HOME
    }

    Box(Modifier.fillMaxSize().background(C.bg)) {
        if (c == null || data[Kind.LIVE] == null) {
            if (starting && loginErr == null) Splash(loginStatus)
            else LoginScreen(prefs, loggingIn, loginErr, loginStatus, loginProgress) { login(it) }
        } else {
            HomeScreen(c, cfg, favs, top == Top.HOME, now, data, errs, epg, recents, { needEpg(it) }, { load(c, it) },
                { playLive(it) }, { openItem(it) }, { hold = it }, { k -> search = k; searching = true }, { settings = true })
            if (searching) SearchScreen(search, data, epg, now, cfg, top == Top.SEARCH, { needEpg(it) }, { playLive(it) }, { openItem(it) }, { hold = it }) { searching = false }
            if (settings) SettingsScreen(cfg, favs,
                Triple(data[Kind.LIVE].orEmpty().size, data[Kind.MOVIE].orEmpty().size, data[Kind.SERIES].orEmpty().size), top == Top.SETTINGS, lastSync, pending.isNotEmpty(), { syncAll(c) },
                onSignOut = {
                    prefs.edit().remove("server").remove("user").remove("pass").apply()
                    SyncWorker.schedule(ctx, false)
                    Cache.clear(dir)
                    settings = false; creds = null; data.clear(); errs.clear(); epg.clear()
                }, onClose = { settings = false })
            detail?.let { m ->
                MovieDetail(m, m.id in favs.ids, top == Top.DETAIL, onPlay = { vod = listOf(PlayItem(m.name, m.url, false, false)) to 0 },
                    onFav = { favs.toggle(m.id) }, onBack = { detail = null })
            }
            series?.let { m ->
                SeriesScreen(c, m, m.id in favs.ids, top == Top.SERIES, { l, i -> vod = l to i }, { favs.toggle(m.id) }) { series = null }
            }
            vod?.let { (l, i) -> VodPlayer(l, i) { vod = null } }
            live?.let { (l, i) -> LivePlayer(l, i, epg, now, cfg, online, { needEpg(it) }) { live = null } }
            hold?.let { m -> HoldMenu(m, m.id in favs.ids, { favs.toggle(m.id) }) { hold = null } }
        }
        AnimatedVisibility(
            creds != null && (pending.isNotEmpty() || showDone) && (top == Top.HOME || top == Top.SETTINGS || top == Top.SEARCH),
            Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp), enter = fadeIn(), exit = fadeOut()
        ) { SyncBar(pending.toList(), syncTotal, pending.isEmpty()) }
        AnimatedVisibility(!online, Modifier.align(Alignment.TopCenter).padding(top = 128.dp), enter = fadeIn(), exit = fadeOut()) {
            Text("No internet connection \u00b7 Showing saved content", color = Color(0xFFFFD9A0), fontSize = 18.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xCC3A2A10)).padding(horizontal = 22.dp, vertical = 10.dp))
        }
    }
}
