package com.example.iptv

import android.content.SharedPreferences
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object C {
    val bg = Color(0xFF0D0D11)
    val glass = Color(0x8C1C1C22)
    val edge = Color(0x24FFFFFF)
    val t2 = Color(0xA6FFFFFF)
    val live = Color(0xFFFF3B30)
}

class Cfg(private val p: SharedPreferences) {
    var name by mutableStateOf(p.getString("s_name", "") ?: "")
    var greet by mutableStateOf(p.getBoolean("s_greet", true))
    var weather by mutableStateOf(p.getBoolean("s_weather", true))
    var fahrenheit by mutableStateOf(p.getBoolean("s_f", false))
    var h24 by mutableStateOf(p.getBoolean("s_h24", false))
    var rotate by mutableStateOf(p.getBoolean("s_rot", true))
    var ts by mutableStateOf(p.getBoolean("s_ts", false))
    var sortName by mutableStateOf(p.getBoolean("s_sort", false))
    var dailySync by mutableStateOf(p.getBoolean("s_daily", true))
    var subs by mutableStateOf(p.getString("s_subs", "Off") ?: "Off")
    var audio by mutableStateOf(p.getString("s_aud", "Original") ?: "Original")
    fun save() {
        p.edit().putString("s_name", name).putBoolean("s_greet", greet).putBoolean("s_weather", weather)
            .putBoolean("s_f", fahrenheit).putBoolean("s_h24", h24).putBoolean("s_rot", rotate)
            .putBoolean("s_ts", ts).putBoolean("s_sort", sortName).putBoolean("s_daily", dailySync).putString("s_subs", subs).putString("s_aud", audio).apply()
    }
}

class Favs(private val p: SharedPreferences) {
    var ids by mutableStateOf((p.getStringSet("fav", emptySet()) ?: emptySet()).toSet())
    fun toggle(id: String) {
        ids = if (id in ids) ids - id else ids + id
        p.edit().putStringSet("fav", ids).apply()
    }
    fun clear() { ids = emptySet(); p.edit().putStringSet("fav", emptySet()).apply() }
}

fun hsv(h: Float, s: Float, v: Float) = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))

@Composable
fun GenArt(seed: String, modifier: Modifier = Modifier) {
    val h = seed.hashCode().mod(360).toFloat()
    androidx.compose.foundation.layout.Box(
        modifier.background(Brush.linearGradient(listOf(hsv(h, .55f, .6f), hsv((h + 40) % 360, .5f, .32f), C.bg)))
    )
}

@Composable
fun Art(url: String?, seed: String, modifier: Modifier = Modifier, fit: Boolean = false) {
    androidx.compose.foundation.layout.Box(modifier) {
        if (fit) {
            // Channel logo: neutral tile, logo centred, no coloured square behind it.
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Color(0xFF22222A)))
            if (url != null) AsyncImage(url, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(36.dp))
            else Text(
                seed.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() },
                fontSize = 44.sp, fontWeight = FontWeight.Bold, color = Color(0x66FFFFFF),
                modifier = Modifier.align(androidx.compose.ui.Alignment.Center)
            )
        } else {
            GenArt(seed, Modifier.fillMaxSize())
            if (url != null) AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

fun Modifier.glass(shape: Shape) = this.clip(shape).background(C.glass).border(1.dp, C.edge, shape)

/** Focusable surface: white ring, 1.06 zoom, deep shadow. Hold OK (onLong) works with a remote. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Foc(
    modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(14.dp), scaleOn: Float = 1.06f,
    restBg: Color = Color.Transparent, focusBg: Color = restBg,
    onFocus: (() -> Unit)? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit,
    content: @Composable BoxScope.(Boolean) -> Unit
) {
    var f by remember { mutableStateOf(false) }
    var fired by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) scaleOn else 1f, tween(350), label = "s")
    val a by animateFloatAsState(if (f) 1f else 0f, tween(350), label = "a")
    val click by rememberUpdatedState(onClick)
    val long by rememberUpdatedState(onLong)
    val holdScope = rememberCoroutineScope()
    var holdJob by remember { mutableStateOf<Job?>(null) }
    Box(
        modifier.zIndex(if (f) 1f else 0f).scale(s)
            .onFocusChanged {
                val hadFocus = f
                f = it.isFocused
                if (f && !hadFocus) onFocus?.invoke()
                if (hadFocus && !f) {
                    holdJob?.cancel()
                    holdJob = null
                    pressed = false
                    fired = false
                }
            }
            .shadow((18 * a).dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape).background(if (f) focusBg else restBg)
            .border(if (f) 2.5.dp else 1.dp, if (f) Color.White else C.edge, shape)
            .onPreviewKeyEvent { e ->
                // OK is handled here for every item. A key-up only counts if its key-down happened on THIS item,
                // so the release of the press that opened a menu or the guide can never click what appears under it.
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (!ok) false
                else when (e.type) {
                    KeyEventType.KeyDown -> {
                        if (e.nativeKeyEvent.repeatCount == 0) {
                            pressed = true; fired = false; holdJob?.cancel()
                            if (long != null) holdJob = holdScope.launch { delay(350); if (pressed) { fired = true; long?.invoke() } }
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        holdJob?.cancel()
                        val was = pressed; pressed = false
                        if (was && !fired) click()
                        fired = false
                        true
                    }
                    else -> false
                }
            }
            .combinedClickable(onClick = onClick, onLongClick = onLong)
    ) { content(f) }
}

@Composable
fun Pill(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Foc(modifier, shape = RoundedCornerShape(50), restBg = if (selected) Color.White else C.glass,
        focusBg = if (selected) Color.White else Color(0x40FFFFFF), onClick = onClick) {
        Text(text, color = if (selected) C.bg else Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, modifier = Modifier.padding(horizontal = 26.dp, vertical = 12.dp))
    }

fun fmtTime(ms: Long, h24: Boolean): String =
    java.text.SimpleDateFormat(if (h24) "HH:mm" else "h:mm a", java.util.Locale.getDefault()).format(java.util.Date(ms))

fun greeting(ms: Long): String {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    val t = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
    return when {
        t < 300 -> "Good night"; t < 660 -> "Good morning"; t < 810 -> "Have a nice lunch"
        t < 1020 -> "Good afternoon"; t < 1200 -> "Enjoy your dinner"; else -> "Good evening"
    }
}

/** Current and next programme at time [now]. */
fun List<Prog>.nowNext(now: Long): Pair<Prog?, Prog?> {
    val i = indexOfFirst { now < it.end }
    if (i < 0) return null to null
    val cur = this[i]
    return if (now >= cur.start) cur to getOrNull(i + 1) else null to cur
}

fun streamUrl(m: Media, ts: Boolean): String =
    if (ts && m.id.startsWith("x") && m.url.endsWith(".m3u8")) m.url.removeSuffix(".m3u8") + ".ts" else m.url
