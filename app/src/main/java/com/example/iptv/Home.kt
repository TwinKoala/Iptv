package com.example.iptv

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class Shelf(val title: String, val items: List<Media>)

private val TABS = listOf("For You", "Live", "Movies", "Shows")

private fun wxText(code: Int) = when (code) {
    0 -> "Clear"; 1, 2 -> "Partly cloudy"; 3 -> "Cloudy"; 45, 48 -> "Fog"
    in 51..57 -> "Drizzle"; in 61..67 -> "Rain"; in 71..77 -> "Snow"; in 80..82 -> "Showers"
    in 95..99 -> "Thunderstorm"; else -> "Cloudy"
}

@Composable
fun HomeScreen(
    creds: Creds, cfg: Cfg, favs: Favs, enabled: Boolean, now: Long,
    data: Map<Kind, List<Media>>, errs: Map<Kind, String>, epg: Map<String, List<Prog>>, recents: List<Media>,
    needEpg: (List<Media>) -> Unit, retry: (Kind) -> Unit,
    playLive: (Media) -> Unit, open: (Media) -> Unit, onHold: (Media) -> Unit,
    onSearch: (Kind?) -> Unit, onSettings: () -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    val navFocus = remember { FocusRequester() }
    val heroFocus = remember { FocusRequester() }
    val chipFirst = remember { FocusRequester() }
    val firstCard = remember { FocusRequester() }
    LaunchedEffect(enabled) { if (enabled) { delay(250); try { navFocus.requestFocus() } catch (_: Exception) {} } }
    val catSel = remember { mutableStateMapOf<Int, Int>() }
    val wx by produceState<Pair<Double, Int>?>(null) {
        while (true) {
            value = withContext(Dispatchers.IO) { Repo.weather() } ?: value
            delay(if (value == null) 60_000L else 30 * 60_000L)
        }
    }
    val rawLive = data[Kind.LIVE]
    val liveL = remember(rawLive, cfg.sortName) { if (cfg.sortName) rawLive.orEmpty().sortedBy { it.name } else rawLive.orEmpty() }
    val movies = data[Kind.MOVIE]
    val series = data[Kind.SERIES]
    val favLive = remember(liveL, favs.ids) { liveL.filter { it.id in favs.ids } }
    val favVod = remember(movies, series, favs.ids) { (movies.orEmpty() + series.orEmpty()).filter { it.id in favs.ids } }

    val heroItems: List<Media> = when (tab) {
        0 -> favLive.take(4).ifEmpty { movies.orEmpty().take(4) }.ifEmpty { liveL.take(4) }
        1 -> liveL.take(4)
        2 -> movies.orEmpty().take(4)
        else -> series.orEmpty().take(4)
    }
    var heroIdx by remember(tab) { mutableIntStateOf(0) }
    LaunchedEffect(tab, heroItems.size, cfg.rotate) {
        while (cfg.rotate && heroItems.size > 1) { delay(8000); heroIdx = (heroIdx + 1) % heroItems.size }
    }
    val hero = if (heroItems.isEmpty()) null else heroItems[heroIdx % heroItems.size]

    val kind = when (tab) { 1 -> Kind.LIVE; 2 -> Kind.MOVIE; 3 -> Kind.SERIES; else -> null }
    val list: List<Media>? = when (kind) { Kind.LIVE -> liveL; null -> null; else -> data[kind] }
    val cats = remember(list) { list.orEmpty().map { it.cat }.distinct() }
    val sel = catSel[tab] ?: 0
    val err = kind?.let { errs[it] }
    val shelves: List<Shelf> = remember(tab, list, sel, favLive, favVod, recents, liveL) {
        when {
            tab == 0 -> buildList {
                if (favLive.isNotEmpty()) add(Shelf("Favourite Channels", favLive))
                if (favVod.isNotEmpty()) add(Shelf("Favourite Movies & Shows", favVod))
                if (recents.isNotEmpty()) add(Shelf("Recently Watched", recents))
                if (favLive.isEmpty() && favVod.isEmpty() && liveL.isNotEmpty()) add(Shelf("Suggested channels \u00b7 hold OK to add a favourite", liveL.take(30)))
            }
            list == null -> emptyList()
            sel == 0 -> cats.take(25).map { c -> Shelf(c, list.filter { it.cat == c }.take(20)) }
            else -> list.filter { it.cat == cats.getOrNull(sel - 1) }.chunked(8).mapIndexed { i, ch ->
                Shelf(if (i == 0) cats[sel - 1] else "${cats[sel - 1]} \u00b7 more", ch)
            }
        }
    }
    val hasChips = kind != null && err == null && list != null
    val chipDown = if (shelves.isNotEmpty()) firstCard else FocusRequester.Default
    val afterHero = if (hasChips) chipFirst else chipDown
    val afterTop = if (hero != null) heroFocus else afterHero
    val upTarget = if (hasChips) chipFirst else if (hero != null) heroFocus else navFocus
    val listState = rememberLazyListState()
    val sc = rememberCoroutineScope()
    val topPx = with(LocalDensity.current) { 300.dp.roundToPx() }
    val base = 1 + (if (hasChips) 1 else 0)
    LaunchedEffect(tab) { listState.scrollToItem(0) }
    LaunchedEffect(shelves, hero) {
        needEpg((shelves.flatMap { it.items }.filter { it.kind == Kind.LIVE }.take(40)) + listOfNotNull(hero).filter { it.kind == Kind.LIVE })
    }

    Box(Modifier.fillMaxSize().background(C.bg).focusProperties { canFocus = enabled }) {
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 220.dp)) {
            item(key = "hero") {
                Hero(hero, heroItems.size, heroIdx % maxOf(1, heroItems.size), epg, now, hero != null && hero.id in favs.ids, heroFocus, afterHero,
                    onWatch = { hero?.let { if (it.kind == Kind.LIVE) playLive(it) else open(it) } },
                    onFav = { hero?.let { favs.toggle(it.id) } })
            }
            if (kind != null && err == null && list != null) item(key = "chips") {
                LazyRow(contentPadding = PaddingValues(horizontal = 80.dp, vertical = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    item { Pill("All", sel == 0, Modifier.focusRequester(chipFirst).focusProperties { down = chipDown }) { catSel[tab] = 0 } }
                    items(cats.size) { i -> Pill(cats[i], sel == i + 1, Modifier.focusProperties { down = chipDown }) { catSel[tab] = i + 1 } }
                }
            }
            when {
                err != null -> item { Estate("We couldn\u2019t load ${TABS[tab]}", err, "Try again") { kind?.let(retry) } }
                kind != null && list == null -> item { Estate("Loading ${TABS[tab]}\u2026", "This can take a moment on large playlists.") }
                shelves.isEmpty() && tab == 0 -> item { Estate("No favourites yet", "Hold OK on any channel, movie or show to add it here.") }
                shelves.isEmpty() -> item { Estate("Nothing here yet", "This section has no titles.") }
                else -> itemsIndexed(shelves) { si, sh -> ShelfRow(sh.title, sh.items, epg, now, cfg, playLive, open, onHold, if (si == 0) firstCard else null, if (si == 0) upTarget else null) {
                    sc.launch { if (si == 0) listState.animateScrollToItem(0) else listState.animateScrollToItem(base + si, -topPx) }
                } }
            }
        }
        TopBar(tab, { tab = it }, cfg, creds, now, wx, navFocus, afterTop, { onSearch(kind) }, onSettings)
    }
}

@Composable
fun Estate(title: String, text: String, button: String? = null, onClick: () -> Unit = {}) =
    Column(Modifier.padding(horizontal = 80.dp, vertical = 48.dp).widthIn(max = 900.dp)) {
        Text(title, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        Text(text, fontSize = 20.sp, color = C.t2, modifier = Modifier.padding(top = 10.dp, bottom = 24.dp))
        if (button != null) Foc(shape = RoundedCornerShape(50), restBg = Color.White, onClick = onClick) {
            Text(button, color = C.bg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 34.dp, vertical = 16.dp))
        }
    }

@Composable
private fun TopBar(
    tab: Int, onTab: (Int) -> Unit, cfg: Cfg, creds: Creds, now: Long, wx: Pair<Double, Int>?, firstFocus: FocusRequester, downTarget: FocusRequester,
    onSearch: () -> Unit, onSettings: () -> Unit
) {
    val who = cfg.name.ifBlank { creds.user }
    Box(Modifier.fillMaxWidth().height(150.dp).background(Brush.verticalGradient(listOf(C.bg.copy(alpha = 0.9f), Color.Transparent))))
    Box(Modifier.fillMaxWidth().padding(start = 80.dp, end = 80.dp, top = 48.dp)) {
        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                Text("S", color = C.bg, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            if (cfg.greet) Text(
                buildAnnotatedString {
                    append(greeting(now))
                    if (who.isNotBlank()) { append(", "); withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold)) { append(who) } }
                },
                color = C.t2, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = 12.dp)
            )
        }
        Row(Modifier.align(Alignment.Center).glass(RoundedCornerShape(50)).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            TABS.forEachIndexed { i, t ->
                Foc((if (i == 0) Modifier.focusRequester(firstFocus) else Modifier).focusProperties { down = downTarget }, shape = RoundedCornerShape(50), restBg = if (i == tab) Color(0x29FFFFFF) else Color.Transparent, focusBg = Color(0x40FFFFFF), onClick = { onTab(i) }) {
                    Text(t, color = if (i == tab) Color.White else C.t2, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp))
                }
            }
            Foc(Modifier.focusProperties { down = downTarget }, shape = RoundedCornerShape(50), focusBg = Color(0x40FFFFFF), onClick = onSearch) {
                Icon(Icons.Rounded.Search, "Search", tint = C.t2, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp).size(24.dp))
            }
        }
        Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            if (cfg.weather) Text(
                if (wx == null) "Weather unavailable" else {
                    val t = if (cfg.fahrenheit) wx.first * 9 / 5 + 32 else wx.first
                    "${Math.round(t)}\u00b0 ${wxText(wx.second)} \u00b7 Stockholm"
                },
                color = C.t2, fontSize = 18.sp, maxLines = 1,
                modifier = Modifier.glass(RoundedCornerShape(50)).padding(horizontal = 20.dp, vertical = 10.dp)
            )
            Text(fmtTime(now, cfg.h24), color = C.t2, fontSize = 20.sp)
            Foc(Modifier.focusProperties { down = downTarget }, shape = CircleShape, restBg = Color(0xFF8AB4F8), onClick = onSettings) {
                Text(who.firstOrNull()?.uppercase() ?: "S", color = C.bg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.size(44.dp).wrapContentSize(Alignment.Center))
            }
        }
    }
}

@Composable
private fun Hero(
    m: Media?, count: Int, idx: Int, epg: Map<String, List<Prog>>, now: Long, fav: Boolean,
    focus: FocusRequester, below: FocusRequester,
    onWatch: () -> Unit, onFav: () -> Unit
) {
    Box(Modifier.fillMaxWidth().height(626.dp)) {
        Crossfade(m, animationSpec = tween(500), label = "hero") { x ->
            Box(Modifier.fillMaxSize()) {
                if (x?.kind == Kind.LIVE) Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF1E1E26), C.bg))))
                else GenArt(x?.name ?: "none", Modifier.fillMaxSize())
                if (x != null && x.img != null) {
                    if (x.kind == Kind.LIVE) AsyncImage(x.img, null, contentScale = ContentScale.Fit,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 240.dp, top = 40.dp).size(360.dp))
                    else AsyncImage(x.img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.55f))
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to C.bg, 0.18f to C.bg, 0.7f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Transparent, 0.95f to C.bg, 1f to C.bg)))
        if (m != null) Column(Modifier.align(Alignment.BottomStart).padding(start = 80.dp, bottom = 44.dp).width(900.dp)) {
            val (cur, nxt) = epg[m.id].orEmpty().nowNext(now)
            val meta = if (m.kind == Kind.LIVE) "Live \u00b7 ${m.cat}"
            else listOfNotNull(if (m.kind == Kind.MOVIE) "Movie" else "Series", m.cat, m.rating).joinToString(" \u00b7 ")
            Text(meta, color = C.t2, fontSize = 18.sp, maxLines = 1)
            Text(m.name, fontSize = 48.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.96).sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 12.dp))
            val syn = if (m.kind == Kind.LIVE) listOfNotNull(cur?.let { "Now: ${it.title}" }, nxt?.let { "Next: ${it.title}" }).joinToString(" \u00b7 ")
            else m.plot.orEmpty()
            if (syn.isNotBlank()) Text(syn, color = Color(0xD9FFFFFF), fontSize = 20.sp, lineHeight = 29.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 760.dp))
            Spacer(Modifier.height(26.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Foc(Modifier.focusRequester(focus).focusProperties { down = below }, shape = RoundedCornerShape(50), restBg = Color.White, onClick = onWatch) {
                    Row(Modifier.padding(horizontal = 34.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = C.bg, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (m.kind == Kind.SERIES) "Episodes" else "Watch Now", color = C.bg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Foc(Modifier.focusProperties { down = below }, shape = RoundedCornerShape(50), restBg = C.glass, focusBg = Color(0x40FFFFFF), onClick = onFav) {
                    Text(if (fav) "Remove Favourite" else "+ Favourite", fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 34.dp, vertical = 16.dp))
                }
            }
        }
        if (count > 1) Row(Modifier.align(Alignment.BottomEnd).padding(end = 80.dp, bottom = 56.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(count) { i ->
                Box(Modifier.height(8.dp).width(if (i == idx) 28.dp else 8.dp).clip(CircleShape).background(if (i == idx) Color.White else Color(0x66FFFFFF)))
            }
        }
    }
}

@Composable
fun ShelfRow(
    title: String, list: List<Media>, epg: Map<String, List<Prog>>, now: Long, cfg: Cfg,
    playLive: (Media) -> Unit, open: (Media) -> Unit, onHold: (Media) -> Unit, firstFocus: FocusRequester? = null,
    upTo: FocusRequester? = null, onFocused: (() -> Unit)? = null
) {
    Column {
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 80.dp, top = 8.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 80.dp, vertical = 24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            itemsIndexed(list) { i, m ->
                val mod = (if (i == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier)
                    .then(if (upTo != null) Modifier.focusProperties { up = upTo } else Modifier)
                if (m.kind == Kind.LIVE) LiveCard(m, epg[m.id], now, { playLive(m) }, { onHold(m) }, mod, onFocused)
                else PosterCard(m, { open(m) }, { onHold(m) }, mod, onFocused)
            }
        }
    }
}

@Composable
fun LiveCard(m: Media, progs: List<Prog>?, now: Long, onClick: () -> Unit, onLong: () -> Unit, modifier: Modifier = Modifier, onFocus: (() -> Unit)? = null) {
    val (cur, nxt) = progs.orEmpty().nowNext(now)
    Column(Modifier.width(352.dp)) {
        Foc(modifier.size(352.dp, 198.dp), onFocus = onFocus, onLong = onLong, onClick = onClick) {
            Art(m.img, m.name, Modifier.fillMaxSize(), fit = true)
            if (cur != null) Box(Modifier.align(Alignment.BottomStart).padding(12.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x4DFFFFFF))) {
                val frac = ((now - cur.start).toFloat() / (cur.end - cur.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color.White))
            }
        }
        Text(m.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 14.dp))
        fun line(label: String, v: String) = buildAnnotatedString {
            withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold)) { append("$label  ") }; append(v)
        }
        when {
            progs == null -> Text("Loading guide\u2026", color = C.t2, fontSize = 15.sp)
            progs.isEmpty() -> Text("Guide unavailable", color = C.t2, fontSize = 15.sp)
            else -> {
                Text(line("Now", cur?.title ?: "\u2014"), color = C.t2, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (nxt != null) Text(line("Next", "${fmtTime(nxt.start, false)} \u00b7 ${nxt.title}"), color = C.t2, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun PosterCard(m: Media, onClick: () -> Unit, onLong: () -> Unit, modifier: Modifier = Modifier, onFocus: (() -> Unit)? = null) {
    Column(Modifier.width(200.dp)) {
        Foc(modifier.size(200.dp, 300.dp), onFocus = onFocus, onLong = onLong, onClick = onClick) { Art(m.img, m.name, Modifier.fillMaxSize()) }
        Text(m.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 14.dp))
        Text(listOfNotNull(m.cat, m.rating).joinToString(" \u00b7 "), color = C.t2, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
