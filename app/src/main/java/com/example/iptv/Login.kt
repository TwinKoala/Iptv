package com.example.iptv

import android.content.SharedPreferences
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shown while a saved library opens, instead of the sign-in form. */
@Composable
fun Splash(status: String?) = Box(Modifier.fillMaxSize().background(C.bg), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            Text("S", color = C.bg, fontSize = 36.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(24.dp))
        Text("Streamer", fontSize = 40.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(status ?: "Opening your library\u2026", color = C.t2, fontSize = 20.sp)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LoginScreen(prefs: SharedPreferences, loading: Boolean, error: String?, status: String?, progress: Float, onGo: (Creds) -> Unit) {
    var m3u by remember { mutableStateOf((prefs.getString("server", "") ?: "").isNotBlank() && (prefs.getString("user", "") ?: "").isBlank()) }
    var server by remember { mutableStateOf(prefs.getString("server", "") ?: "") }
    var user by remember { mutableStateOf(prefs.getString("user", "") ?: "") }
    var pass by remember { mutableStateOf(prefs.getString("pass", "") ?: "") }
    var local by remember { mutableStateOf<String?>(null) }
    val msg = local ?: error
    val sh = RoundedCornerShape(16.dp)
    val kb = LocalSoftwareKeyboardController.current
    val fm = LocalFocusManager.current

    fun go() {
        local = null
        when {
            server.isBlank() -> local = if (m3u) "Paste your M3U link." else "Enter your server address."
            !m3u && (user.isBlank() || pass.isBlank()) -> local = "Enter your username and password."
            else -> { kb?.hide(); fm.clearFocus(); onGo(Creds(server.trim(), if (m3u) "" else user.trim(), if (m3u) "" else pass.trim())) }
        }
    }

    Box(Modifier.fillMaxSize().background(C.bg)) {
        GenArt("streamer night", Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0x1A0D0D11), 0.78f to C.bg, 1f to C.bg)))
        Column(Modifier.align(Alignment.BottomStart).padding(start = 80.dp, bottom = 140.dp).width(760.dp)) {
            Box(Modifier.size(72.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                Text("S", color = C.bg, fontSize = 36.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(28.dp))
            Text("Streamer", fontSize = 64.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.3).sp)
            Spacer(Modifier.height(12.dp))
            Text("Live TV, movies and shows from your own playlist.", fontSize = 24.sp, color = C.t2)
        }
        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 80.dp).width(720.dp).glass(RoundedCornerShape(32.dp)).padding(48.dp)
        ) {
            Text("Sign in", fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Text(if (m3u) "Paste your M3U playlist link" else "Enter your playlist details", fontSize = 20.sp, color = C.t2,
                modifier = Modifier.padding(top = 6.dp, bottom = 24.dp))
            if (msg != null) Text(msg, color = Color(0xFFFFB3AD), fontSize = 18.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x24FF453A)).padding(16.dp))
            if (msg != null) Spacer(Modifier.height(16.dp))
            OutlinedTextField(server, { server = it }, label = { Text(if (m3u) "M3U link" else "Server URL") }, singleLine = true, shape = sh, modifier = Modifier.fillMaxWidth())
            if (!m3u) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true, shape = sh, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, singleLine = true, shape = sh,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(24.dp))
            Foc(Modifier.fillMaxWidth(), shape = RoundedCornerShape(50), restBg = Color.White, onClick = { if (!loading) go() }) {
                Text(if (loading) "Signing in\u2026" else "Sign in", color = C.bg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(16.dp))
            }
            Spacer(Modifier.height(12.dp))
            Foc(Modifier.fillMaxWidth(), shape = RoundedCornerShape(50), restBg = C.glass, focusBg = Color(0x40FFFFFF),
                onClick = { m3u = !m3u; local = null }) {
                Text(if (m3u) "Use username and password instead" else "Use an M3U link instead", fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(16.dp))
            }
            if (loading && status != null) {
                val p by animateFloatAsState(progress, tween(400), label = "lp")
                Text(status, color = C.t2, fontSize = 16.sp, modifier = Modifier.padding(top = 16.dp))
                Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x4DFFFFFF))) {
                    Box(Modifier.fillMaxWidth(p).fillMaxHeight().background(Color.White))
                }
            }
        }
    }
}
