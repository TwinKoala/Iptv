package com.example.iptv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/* ---------- Hold-OK favourites menu ---------- */
@Composable
fun HoldMenu(m: Media, fav: Boolean, onToggle: () -> Unit, onDismiss: () -> Unit) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); try { fr.requestFocus() } catch (_: Exception) {} }
    val shape = RoundedCornerShape(28.dp)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(560.dp).clip(shape).background(Color(0xF01C1C22)).border(1.dp, C.edge, shape).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(m.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Foc(Modifier.fillMaxWidth().focusRequester(fr), shape = RoundedCornerShape(16.dp), scaleOn = 1.03f, restBg = C.glass,
                onClick = { onToggle(); onDismiss() }) {
                Text(if (fav) "Remove from Favourites" else "Add to Favourites", fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp))
            }
            Foc(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), scaleOn = 1.03f, restBg = C.glass, onClick = onDismiss) {
                Text("Cancel", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp))
            }
        }
    }
}

/* ---------- Search with on-screen QWERTY ---------- */
private class Hay(val m: Media, val s: String)

@Composable
fun SearchScreen(
    scope: Kind?, data: Map<Kind, List<Media>>, epg: Map<String, List<Prog>>, now: Long, cfg: Cfg, enabled: Boolean,
    needEpg: (List<Media>) -> Unit, playLive: (Media) -> Unit, open: (Media) -> Unit, onHold: (Media) -> Unit, onClose: () -> Unit
) {
    BackHandler(enabled = enabled, onBack = onClose)
    var q by remember { mutableStateOf("") }
    val kinds = remember(scope) { if (scope == null) listOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES) else listOf(scope) }
    val label = when (scope) { null -> "Search channels, movies and shows"; Kind.LIVE -> "Search live channels"; Kind.MOVIE -> "Search movies"; Kind.SERIES -> "Search shows" }
    val live = data[Kind.LIVE]; val mov = data[Kind.MOVIE]; val ser = data[Kind.SERIES]

    // Lower-cased search index, built once and off the main thread.
    var index by remember { mutableStateOf<Map<Kind, List<Hay>>>(emptyMap()) }
    LaunchedEffect(live, mov, ser, scope) {
        index = withContext(Dispatchers.Default) {
            kinds.associateWith { k -> data[k].orEmpty().map { Hay(it, (it.name + " " + it.cat).lowercase()) } }
        }
    }
    // Results are computed in the background after a short pause in typing, so every key press stays instant.
    var shelves by remember { mutableStateOf<List<Shelf>>(emptyList()) }
    var ready by remember { mutableStateOf(false) }
    val epgSnapshot = if (q.isNotBlank() && Kind.LIVE in kinds) (epg as? SnapshotStateMap<String, List<Prog>>)?.toMap() ?: epg else emptyMap()
    LaunchedEffect(q, index, epgSnapshot) {
        if (index.isEmpty()) return@LaunchedEffect
        if (q.isNotEmpty()) delay(220)
        val query = q.trim().lowercase()
        val epgCopy = epgSnapshot
        shelves = withContext(Dispatchers.Default) {
            kinds.mapNotNull { k ->
                val hay = index[k].orEmpty()
                var hits = hay.asSequence().filter { query.isEmpty() || it.s.contains(query) }.map { it.m }.take(60).toList()
                if (k == Kind.LIVE && query.isNotEmpty() && hits.size < 60) {
                    val ids = epgCopy.entries.filter { e -> e.value.nowNext(now).first?.title?.lowercase()?.contains(query) == true }.map { it.key }.toSet()
                    if (ids.isNotEmpty()) hits = (hits + hay.asSequence().map { it.m }.filter { it.id in ids }.take(60)).distinctBy { it.id }.take(60)
                }
                if (hits.isEmpty()) null
                else Shelf("${when (k) { Kind.LIVE -> "Channels"; Kind.MOVIE -> "Movies"; Kind.SERIES -> "Shows" }} \u00b7 ${if (hits.size >= 60) "60+" else hits.size.toString()}", hits)
            }
        }
        ready = true
    }
    LaunchedEffect(shelves) { needEpg(shelves.flatMap { it.items }.filter { it.kind == Kind.LIVE }.take(30)) }
    val first = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    val resDown = if (shelves.isNotEmpty()) Modifier.focusProperties { down = firstResult } else Modifier
    LaunchedEffect(Unit) { delay(120); try { first.requestFocus() } catch (_: Exception) {} }

    // Leave room for results beneath all five keyboard rows on a 960 × 540 dp TV layout.
    val compact = LocalConfiguration.current.screenHeightDp < 800
    Column(Modifier.fillMaxSize().background(C.bg).focusProperties { canFocus = enabled }.padding(top = if (compact) 40.dp else 96.dp)) {
        Text(label, color = C.t2, fontSize = 22.sp, modifier = Modifier.padding(start = 80.dp, bottom = if (compact) 10.dp else 14.dp))
        Row(Modifier.padding(start = 80.dp).width(810.dp).height(if (compact) 52.dp else 76.dp).glass(RoundedCornerShape(50)).padding(horizontal = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            if (q.isEmpty()) Text("Type to search", color = C.t2, fontSize = 32.sp) else Text(q, fontSize = 32.sp, maxLines = 1)
            Box(Modifier.padding(start = 4.dp).width(3.dp).height(36.dp).background(Color.White))
        }
        Spacer(Modifier.height(if (compact) 12.dp else 18.dp))
        Box(Modifier.padding(start = 80.dp)) {
            Keyboard(first, resDown, compact, { if (q.length < 24) q += it }, { q = q.dropLast(1) }, { q = "" })
        }
        if (ready && shelves.isEmpty()) Text("No results for \u201c$q\u201d", color = C.t2, fontSize = 22.sp, modifier = Modifier.padding(horizontal = 80.dp, vertical = 32.dp))
        else LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(shelves) { si, sh -> ShelfRow(sh.title, sh.items, epg, now, cfg, playLive, open, onHold, if (si == 0) firstResult else null) }
        }
    }
}

@Composable
private fun Keyboard(first: FocusRequester, down: Modifier, compact: Boolean, onKey: (String) -> Unit, onDelete: () -> Unit, onClear: () -> Unit) {
    val rows = remember { listOf("1234567890", "QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM") }
    val keyHeight = if (compact) 44.dp else 68.dp
    val rowGap = if (compact) 6.dp else 10.dp
    Column(Modifier.glass(RoundedCornerShape(28.dp)).padding(horizontal = 20.dp, vertical = if (compact) 10.dp else 20.dp), verticalArrangement = Arrangement.spacedBy(rowGap)) {
        rows.forEachIndexed { ri, row ->
            Row(Modifier.padding(start = listOf(0, 0, 34, 68)[ri].dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { ch ->
                    val mod = if (ri == 1 && ch == 'Q') Modifier.focusRequester(first) else Modifier
                    Key(ch.toString(), 68.dp, keyHeight, mod) { onKey(ch.lowercase()) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Key("Space", 322.dp, keyHeight, down) { onKey(" ") }
            Key("Delete", 214.dp, keyHeight, down) { onDelete() }
            Key("Clear", 214.dp, keyHeight, down) { onClear() }
        }
    }
}

@Composable
private fun Key(label: String, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Foc(modifier.size(w, h), shape = RoundedCornerShape(16.dp), scaleOn = 1.08f, restBg = Color(0x1AFFFFFF), focusBg = Color.White, onClick = onClick) { f ->
        Text(label, color = if (f) C.bg else Color.White, fontSize = if (label.length > 1) 20.sp else 26.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.Center))
    }

/* ---------- Settings ---------- */
@Composable
private fun SRow(label: String, value: String, onChange: (Int) -> Unit, modifier: Modifier = Modifier) =
    Foc(
        modifier.fillMaxWidth().height(72.dp).onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) {
                onChange(if (e.key == Key.DirectionRight) 1 else -1); true
            } else false
        },
        shape = RoundedCornerShape(16.dp), scaleOn = 1.02f, restBg = C.glass, focusBg = Color(0x33FFFFFF), onClick = { onChange(1) }
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 22.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(value, fontSize = 22.sp, color = C.t2)
        }
    }

private fun <T> cycle(cur: T, opts: List<T>, d: Int): T = opts[(opts.indexOf(cur).coerceAtLeast(0) + d + opts.size) % opts.size]

@Composable
fun SettingsScreen(
    cfg: Cfg, favs: Favs, counts: Triple<Int, Int, Int>, guideInfo: String, enabled: Boolean,
    lastSync: Long, syncing: Boolean, onSync: () -> Unit,
    onSignOut: () -> Unit, onClose: () -> Unit
) {
    BackHandler(enabled = enabled, onBack = onClose)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var editName by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(note) { if (note != null) { delay(2500); note = null } }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); try { first.requestFocus() } catch (_: Exception) {} }
    fun onOff(b: Boolean) = if (b) "On" else "Off"

    Row(Modifier.fillMaxSize().background(C.bg).focusProperties { canFocus = enabled }) {
        Column(Modifier.width(560.dp).padding(start = 80.dp, top = 150.dp, end = 40.dp)) {
            Text("Settings", fontSize = 48.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.96).sp)
            Text("Left / Right to change \u00b7 OK to select \u00b7 Back to return", color = C.t2, fontSize = 18.sp, lineHeight = 27.sp,
                modifier = Modifier.padding(top = 14.dp))
            if (note != null) Text(note!!, color = Color.White, fontSize = 20.sp, modifier = Modifier.padding(top = 28.dp))
        }
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(top = 100.dp, end = 80.dp, bottom = 80.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { SRow("Your name", cfg.name.ifBlank { "Use my username" }, { editName = true }, Modifier.focusRequester(first)) }
            item { SRow("Greeting", onOff(cfg.greet), { cfg.greet = !cfg.greet; cfg.save() }) }
            item { SRow("Weather", onOff(cfg.weather), { cfg.weather = !cfg.weather; cfg.save() }) }
            item { SRow("Temperature unit", if (cfg.fahrenheit) "\u00b0F" else "\u00b0C", { cfg.fahrenheit = !cfg.fahrenheit; cfg.save() }) }
            item { SRow("City", "Stockholm", { note = "More cities are coming soon." }) }
            item { SRow("Clock", if (cfg.h24) "24-hour" else "12-hour", { cfg.h24 = !cfg.h24; cfg.save() }) }
            item { SRow("Hero auto-rotate", onOff(cfg.rotate), { cfg.rotate = !cfg.rotate; cfg.save() }) }
            item { SRow("Stream format", if (cfg.ts) "TS (.ts)" else "HLS (.m3u8)", { cfg.ts = !cfg.ts; cfg.save() }) }
            item { SRow("Subtitles", cfg.subs, { d -> cfg.subs = cycle(cfg.subs, listOf("Off", "English", "Swedish"), d); cfg.save() }) }
            item { SRow("Audio language", cfg.audio, { d -> cfg.audio = cycle(cfg.audio, listOf("Original", "English", "Swedish"), d); cfg.save() }) }
            item { SRow("Sort live channels", if (cfg.sortName) "Name" else "Channel number", { cfg.sortName = !cfg.sortName; cfg.save() }) }
            item { SRow("Sync library", if (syncing) "Syncing\u2026" else if (lastSync > 0) "Last synced ${fmtTime(lastSync, cfg.h24)}" else "Not synced yet", { if (!syncing) onSync() }) }
            item { SRow("Daily background sync", onOff(cfg.dailySync), { cfg.dailySync = !cfg.dailySync; cfg.save(); SyncWorker.schedule(ctx, cfg.dailySync) }) }
            item { SRow("Clear favourites", "${favs.ids.size} saved", { favs.clear(); note = "Favourites cleared." }) }
            item { SRow("Sign out", "", { onSignOut() }) }
            item { SRow("Guide data", guideInfo, { }) }
            item { SRow("About", "${counts.first} channels \u00b7 ${counts.second} movies \u00b7 ${counts.third} shows", { }) }
        }
    }
    if (editName) {
        var t by remember { mutableStateOf(cfg.name) }
        Dialog(onDismissRequest = { editName = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.width(560.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xF01C1C22)).padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Your name", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(t, { if (it.length <= 16) t = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Foc(Modifier.fillMaxWidth(), shape = RoundedCornerShape(50), restBg = Color.White, onClick = { cfg.name = t.trim(); cfg.save(); editName = false }) {
                    Text("Save", color = C.bg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center).padding(16.dp))
                }
            }
        }
    }
}

/* ---------- Movie detail ---------- */
@Composable
fun MovieDetail(m: Media, fav: Boolean, enabled: Boolean, onPlay: () -> Unit, onFav: () -> Unit, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(120); try { fr.requestFocus() } catch (_: Exception) {} }
    Box(Modifier.fillMaxSize().background(C.bg).focusProperties { canFocus = enabled }) {
        GenArt(m.name, Modifier.fillMaxSize())
        if (m.img != null) AsyncImage(m.img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.5f))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to C.bg, 0.2f to C.bg, 0.75f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.5f to Color.Transparent, 1f to C.bg)))
        Column(Modifier.align(Alignment.CenterStart).padding(start = 80.dp).width(900.dp)) {
            Text(listOfNotNull("Movie", m.cat, m.rating).joinToString(" \u00b7 "), color = C.t2, fontSize = 18.sp)
            Text(m.name, fontSize = 64.sp, lineHeight = 68.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.3).sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 16.dp))
            if (!m.plot.isNullOrBlank()) Text(m.plot, color = Color(0xD9FFFFFF), fontSize = 20.sp, lineHeight = 29.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 820.dp))
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Foc(Modifier.focusRequester(fr), shape = RoundedCornerShape(50), restBg = Color.White, onClick = onPlay) {
                    Text("Watch Now", color = C.bg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 34.dp, vertical = 16.dp))
                }
                Foc(shape = RoundedCornerShape(50), restBg = C.glass, focusBg = Color(0x40FFFFFF), onClick = onFav) {
                    Text(if (fav) "Remove Favourite" else "+ Favourite", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 34.dp, vertical = 16.dp))
                }
            }
        }
    }
}

/* ---------- Series: seasons and episodes ---------- */
@Composable
fun SeriesScreen(
    creds: Creds, s: Media, fav: Boolean, enabled: Boolean,
    onPlay: (List<PlayItem>, Int) -> Unit, onFav: () -> Unit, onBack: () -> Unit
) {
    BackHandler(enabled = enabled, onBack = onBack)
    var eps by remember { mutableStateOf<List<Episode>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var season by remember { mutableIntStateOf(1) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(s, tries) {
        err = null
        try {
            val e = withContext(Dispatchers.IO) { Repo.episodes(creds, s.id.drop(1)) }
            eps = e; season = e.firstOrNull()?.season ?: 1
        } catch (ex: Exception) { err = ex.message ?: "Couldn\u2019t load episodes." }
    }
    Row(Modifier.fillMaxSize().background(C.bg).focusProperties { canFocus = enabled }.padding(start = 80.dp, top = 80.dp, end = 80.dp, bottom = 48.dp)) {
        Art(s.img, s.name, Modifier.width(300.dp).height(450.dp).clip(RoundedCornerShape(20.dp)))
        Spacer(Modifier.width(48.dp))
        Column(Modifier.weight(1f)) {
            Text(s.name, fontSize = 48.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.96).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull("Series", s.cat, s.rating).joinToString(" \u00b7 "), color = C.t2, fontSize = 18.sp, modifier = Modifier.padding(top = 6.dp))
            if (!s.plot.isNullOrBlank()) Text(s.plot, color = Color(0xD9FFFFFF), fontSize = 18.sp, lineHeight = 27.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
            Spacer(Modifier.height(16.dp))
            Foc(shape = RoundedCornerShape(50), restBg = C.glass, focusBg = Color(0x40FFFFFF), onClick = onFav) {
                Text(if (fav) "Remove Favourite" else "+ Favourite", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp))
            }
            Spacer(Modifier.height(16.dp))
            val e = eps
            when {
                err != null -> Estate("We couldn\u2019t load episodes", err!!, "Try again") { tries++ }
                e == null -> Text("Loading episodes\u2026", color = C.t2, fontSize = 20.sp)
                e.isEmpty() -> Text("No episodes found.", color = C.t2, fontSize = 20.sp)
                else -> {
                    val seasons = e.map { it.season }.distinct()
                    val list = e.filter { it.season == season }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)) {
                        items(seasons) { n -> Pill("Season $n", n == season) { season = n } }
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp, horizontal = 4.dp)) {
                        itemsIndexed(list) { i, ep ->
                            Foc(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), scaleOn = 1.02f, restBg = C.glass, focusBg = Color(0x33FFFFFF), onClick = {
                                onPlay(list.map { PlayItem("${s.name} \u00b7 S${it.season}E${it.num} ${it.title}", it.url, false, false) }, i)
                            }) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("E${ep.num}", color = C.t2, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.width(64.dp))
                                    Text(ep.title, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text("Play", color = C.t2, fontSize = 16.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
