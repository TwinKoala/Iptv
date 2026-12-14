package com.example.iptv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private fun fmtDur(ms: Long): String {
    val s = ms / 1000; val h = s / 3600; val m = (s % 3600) / 60; val x = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, x) else "%d:%02d".format(m, x)
}

/* ---------- Live player: info panel, auto-fading guide, error card ---------- */
@Composable
fun LivePlayer(
    list: List<Media>, start: Int, epg: Map<String, List<Prog>>, now: Long, cfg: Cfg, online: Boolean,
    needEpg: (List<Media>) -> Unit, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    var idx by remember { mutableIntStateOf(start) }
    val curIdx by rememberUpdatedState(idx)
    var infoTick by remember { mutableIntStateOf(0) }
    var info by remember { mutableStateOf(true) }
    var guide by remember { mutableStateOf(false) }
    var guideTick by remember { mutableIntStateOf(0) }
    var err by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var retryTick by remember { mutableIntStateOf(0) }
    var zap by remember { mutableStateOf(false) }
    val player = remember {
        ExoPlayer.Builder(ctx, DefaultRenderersFactory(ctx).setEnableDecoderFallback(true))
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4000, 20000, 2000, 4000).build()).build()
            .also { p -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setForceHighestSupportedBitrate(true).setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE).setMaxVideoBitrate(Int.MAX_VALUE).build() }
    }
    val root = remember { FocusRequester() }
    val retryFr = remember { FocusRequester() }
    val rowFr = remember { FocusRequester() }
    val m = list[idx]
    val n = list.size

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                val u = player.currentMediaItem?.localConfiguration?.uri?.toString() ?: ""
                if (!cfg.ts && list[curIdx].id.startsWith("x") && u.endsWith(".m3u8")) {
                    player.setMediaItem(MediaItem.fromUri(u.removeSuffix(".m3u8") + ".ts")); player.prepare(); player.play()
                } else err = true
            }
            override fun onPlaybackStateChanged(s: Int) {
                buffering = s == Player.STATE_BUFFERING
                if (s == Player.STATE_READY) err = false
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(idx, retryTick) {
        err = false
        infoTick++; zap = true
        if (started) delay(350)   // wait a moment so fast channel flicking doesn't hammer the decoder
        started = true
        player.stop()
        player.setMediaItem(MediaItem.fromUri(streamUrl(list[idx], cfg.ts)))
        player.prepare(); player.playWhenReady = true
        needEpg(listOf(list[idx]))
        delay(1800); zap = false
    }
    LaunchedEffect(infoTick) { info = true; delay(5000); info = false }
    LaunchedEffect(guide, guideTick) { if (guide) { delay(3000); guide = false; infoTick++ } }
    LaunchedEffect(online) { if (online && err) retryTick++ }
    LaunchedEffect(err) { if (err) { delay(100); try { retryFr.requestFocus() } catch (_: Exception) {} } }
    LaunchedEffect(Unit) { root.requestFocus() }
    LaunchedEffect(guide) {
        if (guide) { delay(120); try { rowFr.requestFocus() } catch (_: Exception) {} }
        else { try { root.requestFocus() } catch (_: Exception) {} }
    }
    BackHandler(onBack = onBack)

    Box(
        Modifier.fillMaxSize().background(Color.Black).focusRequester(root).focusable().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            if (guide) { guideTick++; return@onPreviewKeyEvent false }
            when (e.key) {
                Key.DirectionUp, Key.ChannelUp -> { idx = (idx + 1) % n; true }
                Key.DirectionDown, Key.ChannelDown -> { idx = (idx - 1 + n) % n; true }
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (err) false else { guide = true; guideTick++; true }
                else -> { infoTick++; false }
            }
        }
    ) {
        AndroidView(factory = {
            PlayerView(it).apply { this.player = player; useController = false; isFocusable = false; keepScreenOn = true }
        }, modifier = Modifier.fillMaxSize())
        AnimatedVisibility(info || guide || err, enter = fadeIn(tween(400)), exit = fadeOut(tween(600))) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x8C0D0D11), 0.22f to Color.Transparent, 0.52f to Color.Transparent, 1f to Color(0xEB0D0D11))))
        }
        if (buffering && !err) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)

        AnimatedVisibility(zap, Modifier.align(Alignment.TopEnd).padding(top = 96.dp, end = 80.dp), enter = fadeIn(), exit = fadeOut()) {
            Text("${101 + idx}", fontSize = 64.sp, fontWeight = FontWeight.Bold)
        }

        // Info panel
        AnimatedVisibility(info || err, Modifier.align(Alignment.BottomCenter).padding(horizontal = 80.dp, vertical = 48.dp), enter = fadeIn(tween(400)), exit = fadeOut(tween(400))) {
            val (cur, nxt) = epg[m.id].orEmpty().nowNext(now)
            Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(28.dp)).padding(horizontal = 40.dp, vertical = 32.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("${101 + idx}", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = C.t2)
                    Text(m.name, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                    Row(Modifier.clip(RoundedCornerShape(50)).background(C.live).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Color.White))
                        Text("LIVE", fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                Spacer(Modifier.height(18.dp))
                val prog = epg[m.id]
                when {
                    prog == null -> Text("Loading guide\u2026", color = C.t2, fontSize = 18.sp)
                    cur == null -> Text("Guide unavailable for this channel", color = C.t2, fontSize = 18.sp)
                    else -> {
                        val left = maxOf(1L, (cur.end - now) / 60000)
                        Text(cur.title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${fmtTime(cur.start, cfg.h24)} \u2013 ${fmtTime(cur.end, cfg.h24)} \u00b7 $left min left", color = C.t2, fontSize = 18.sp, modifier = Modifier.padding(top = 4.dp))
                        Box(Modifier.padding(vertical = 14.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x4DFFFFFF))) {
                            val frac = ((now - cur.start).toFloat() / (cur.end - cur.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color.White))
                        }
                        if (nxt != null) Text(buildAnnotatedString {
                            withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold)) { append("Next  ") }
                            append("${fmtTime(nxt.start, cfg.h24)} \u00b7 ${nxt.title}")
                        }, color = C.t2, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text("Up / Down  Change channel   \u00b7   OK  Guide   \u00b7   Back  Exit", color = C.t2, fontSize = 15.sp, modifier = Modifier.padding(top = 14.dp))
            }
        }

        // Guide: fades out by itself after 3 s without input
        AnimatedVisibility(guide, Modifier.align(Alignment.CenterEnd),
            enter = fadeIn(tween(300)) + slideInHorizontally(tween(400)) { it / 8 }, exit = fadeOut(tween(600))) {
            val ls = rememberLazyListState()
            LaunchedEffect(Unit) { ls.scrollToItem(maxOf(0, idx - 2)) }
            LaunchedEffect(ls.firstVisibleItemIndex) { needEpg(list.subList(ls.firstVisibleItemIndex.coerceIn(0, list.size), minOf(list.size, ls.firstVisibleItemIndex + 10))) }
            Column(Modifier.width(760.dp).fillMaxHeight().background(Color(0xCC121218)).padding(horizontal = 56.dp, vertical = 80.dp)) {
                Text("Live Guide", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 24.dp))
                LazyColumn(state = ls, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(list) { i, ch ->
                        val (c2, _) = epg[ch.id].orEmpty().nowNext(now)
                        Foc(if (i == idx) Modifier.fillMaxWidth().height(104.dp).focusRequester(rowFr) else Modifier.fillMaxWidth().height(104.dp),
                            shape = RoundedCornerShape(16.dp), scaleOn = 1.02f, restBg = C.glass, focusBg = Color(0x33FFFFFF),
                            onClick = { idx = i; guide = false; infoTick++ }) {
                            Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${101 + i}", color = C.t2, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(72.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(ch.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(c2?.title ?: if (epg[ch.id] == null) "\u2026" else "Guide unavailable", color = C.t2, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (c2 != null) Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x4DFFFFFF))) {
                                        val frac = ((now - c2.start).toFloat() / (c2.end - c2.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                                        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color.White))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Error card
        AnimatedVisibility(err, Modifier.align(Alignment.Center), enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.width(760.dp).glass(RoundedCornerShape(28.dp)).padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (online) "This channel isn\u2019t playing" else "No internet connection", fontSize = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(if (online) "${m.name} isn\u2019t responding right now. It may be down at the provider." else "We\u2019ll keep trying to reconnect. Check your Wi-Fi or router.",
                    color = C.t2, fontSize = 20.sp, lineHeight = 30.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp, bottom = 28.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Foc(Modifier.focusRequester(retryFr), shape = RoundedCornerShape(50), restBg = Color.White, onClick = { retryTick++ }) {
                        Text("Try again", color = C.bg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 34.dp, vertical = 16.dp))
                    }
                    Foc(shape = RoundedCornerShape(50), restBg = C.glass, focusBg = Color(0x40FFFFFF), onClick = { idx = (idx + 1) % n }) {
                        Text("Next channel", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 34.dp, vertical = 16.dp))
                    }
                }
            }
        }
    }
}

/* ---------- Movies and episodes ---------- */
@Composable
fun VodPlayer(items: List<PlayItem>, start: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var idx by remember { mutableIntStateOf(start) }
    val curIdx by rememberUpdatedState(idx)
    var tick by remember { mutableIntStateOf(0) }
    var info by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(true) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    val player = remember {
        ExoPlayer.Builder(ctx).build().also { p -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setForceHighestSupportedBitrate(true).setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE).setMaxVideoBitrate(Int.MAX_VALUE).build() }
    }
    val focus = remember { FocusRequester() }
    val retryFr = remember { FocusRequester() }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) { err = true }
            override fun onPlaybackStateChanged(s: Int) {
                buffering = s == Player.STATE_BUFFERING
                if (s == Player.STATE_READY) err = false
                if (s == Player.STATE_ENDED && curIdx < items.size - 1) idx = curIdx + 1
            }
            override fun onIsPlayingChanged(p: Boolean) { playing = p }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    LaunchedEffect(idx) {
        err = false
        player.setMediaItem(MediaItem.fromUri(items[idx].url)); player.prepare(); player.playWhenReady = true
    }
    LaunchedEffect(idx, tick) { info = true; delay(4000); info = false }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        while (true) {
            try { pos = player.currentPosition; dur = player.duration.coerceAtLeast(0L) } catch (_: Exception) {}
            delay(500)
        }
    }
    LaunchedEffect(err) { if (err) { delay(100); try { retryFr.requestFocus() } catch (_: Exception) {} } }
    BackHandler(onBack = onBack)

    Box(
        Modifier.fillMaxSize().background(Color.Black).focusRequester(focus).focusable().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            if (err) return@onPreviewKeyEvent false
            tick++
            when (e.key) {
                Key.DirectionLeft -> { player.seekTo((player.currentPosition - 10000).coerceAtLeast(0)); true }
                Key.DirectionRight -> { player.seekTo(player.currentPosition + 10000); true }
                Key.DirectionCenter, Key.Enter, Key.MediaPlayPause -> { if (player.isPlaying) player.pause() else player.play(); true }
                Key.DirectionUp, Key.DirectionDown -> true
                else -> false
            }
        }
    ) {
        AndroidView(factory = {
            PlayerView(it).apply { this.player = player; useController = false; isFocusable = false; keepScreenOn = true }
        }, modifier = Modifier.fillMaxSize())
        if (buffering && !err) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        if (!playing && !buffering && !err) Text("Paused", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
        AnimatedVisibility(info || (!playing && !err), Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))).padding(horizontal = 80.dp, vertical = 48.dp)) {
                Text(items[idx].title, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x4DFFFFFF))) {
                    Box(Modifier.fillMaxWidth(if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f).fillMaxHeight().background(Color.White))
                }
                Text("${fmtDur(pos)} / ${fmtDur(dur)}   \u00b7   Left / Right  Skip 10s   \u00b7   OK  Pause", color = C.t2, fontSize = 16.sp, modifier = Modifier.padding(top = 10.dp))
            }
        }
        AnimatedVisibility(err, Modifier.align(Alignment.Center), enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.width(760.dp).glass(RoundedCornerShape(28.dp)).padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("This video can\u2019t be played", fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Text("Check your connection and try again.", color = C.t2, fontSize = 20.sp, modifier = Modifier.padding(top = 12.dp, bottom = 28.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Foc(Modifier.focusRequester(retryFr), shape = RoundedCornerShape(50), restBg = Color.White,
                        onClick = { err = false; player.prepare(); player.play() }) {
                        Text("Try again", color = C.bg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 34.dp, vertical = 16.dp))
                    }
                    Foc(shape = RoundedCornerShape(50), restBg = C.glass, focusBg = Color(0x40FFFFFF), onClick = onBack) {
                        Text("Go back", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 34.dp, vertical = 16.dp))
                    }
                }
            }
        }
    }
}
