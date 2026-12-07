package com.example.iptv

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Glass progress card shown while channels, movies and shows are syncing. */
@Composable
fun SyncBar(pending: List<Kind>, total: Int, done: Boolean, modifier: Modifier = Modifier) {
    val t = maxOf(1, total)
    val frac by animateFloatAsState(if (done) 1f else (t - pending.size).coerceAtLeast(0).toFloat() / t, tween(500), label = "sync")
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(0.3f, 0.85f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "pa")
    val names = pending.joinToString(" and ") { when (it) { Kind.LIVE -> "channels"; Kind.MOVIE -> "movies"; Kind.SERIES -> "shows" } }
    Column(modifier.width(560.dp).glass(RoundedCornerShape(24.dp)).padding(horizontal = 28.dp, vertical = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (done) "Library synced" else "Syncing your library", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (!done) Text("${(frac * 100).toInt()}%", color = C.t2, fontSize = 18.sp)
        }
        if (!done) Text("Loading $names\u2026", color = C.t2, fontSize = 16.sp, modifier = Modifier.padding(top = 4.dp))
        Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x4DFFFFFF))) {
            if (!done) Box(Modifier.fillMaxWidth(minOf(1f, frac + 1f / t)).fillMaxHeight().alpha(pulse).background(Color.White))
            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color.White))
        }
    }
}
