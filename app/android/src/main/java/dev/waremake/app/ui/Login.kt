package dev.waremake.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.waremake.app.Cmd
import kotlinx.coroutines.delay

fun normalizePhone(input: String): String {
    // International number with country code (field shows "+" in front). "00" prefix is accepted too.
    val d = input.filter { it.isDigit() }
    return if (input.trim().startsWith("00")) d.removePrefix("00") else d
}

/** Erscheint-Animation für Login-Elemente: 320 ms easeOut, 40 ms versetzt. */
@Composable
private fun Modifier.rise(i: Int, key: Any?): Modifier {
    val reduced = LocalReducedMotion.current
    val a = remember(key) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(key) { delay(40L * i); a.animateTo(1f, tween(320, easing = EaseOut)) }
    val d = LocalDensity.current
    return graphicsLayer { alpha = a.value; translationY = (1 - a.value) * with(d) { 8.dp.toPx() } }
}

@Composable
fun LoginScreen(kv: Map<String, String?>, link: ServiceLink) {
    val accent = LocalAccent.current
    val code = kv["pairCode"]
    val err = kv["pairError"]
    val state = kv["state"]
    var phone by remember { mutableStateOf("") }
    var requested by remember { mutableStateOf(false) }
    LaunchedEffect(code, err) { if (code != null || err != null) requested = false }
    Box(Modifier.fillMaxSize().shimmerBg(accent)) {
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 28.dp)) {
            if (code == null) LoginNumber(phone, { phone = it }, requested, err, state, kv["stateMsg"]) {
                requested = true; link.send(Cmd.PAIR) { putString("phone", normalizePhone(phone)) }
            } else LoginCode(code, err) { requested = true; link.send(Cmd.PAIR) { putString("phone", normalizePhone(phone)) } }
        }
    }
}

@Composable
private fun ColumnScope.LoginNumber(phone: String, onPhone: (String) -> Unit, requested: Boolean, err: String?, state: String?, stateMsg: String?, onRequest: () -> Unit) {
    val ready = state != null && state != "idle" && state != "crashed"
    Spacer(Modifier.height(40.dp))
    Text("Link with\nWhatsApp", style = T.loginTitle, modifier = Modifier.rise(0, "n"))
    Spacer(Modifier.height(16.dp))
    Text("This app becomes a linked device of your WhatsApp account. Everything runs on this phone, no server.",
        style = T.body.copy(fontSize = 16.sp, lineHeight = 23.sp), color = C.fg2, modifier = Modifier.rise(1, "n"))
    if (state == "loggedOut") Text(stateMsg ?: "Logged out – please link again.", style = T.body, color = C.danger, modifier = Modifier.padding(top = 12.dp))
    Spacer(Modifier.height(28.dp))
    Glass(Modifier.fillMaxWidth().height(58.dp).rise(2, "n"), RoundedCornerShape(29.dp), blur = false, shadow = 0.dp) {
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("+", style = T.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum", fontFamily = Inter), color = C.fg2)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (phone.isEmpty()) Text("country code + number", style = T.body.copy(fontSize = 17.sp), color = C.fg3)
                BasicTextField(phone, onPhone, singleLine = true, textStyle = T.body.copy(fontSize = 17.sp, fontFeatureSettings = "tnum", fontFamily = Inter),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), cursorBrush = SolidColor(LocalAccent.current), modifier = Modifier.fillMaxWidth())
            }
        }
    }
    if (phone.isNotBlank()) Text("Will be sent as +${normalizePhone(phone)}", style = T.meta, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
    if (err != null) Text(err, style = T.body, color = C.danger, modifier = Modifier.padding(top = 14.dp))
    Spacer(Modifier.weight(1f).heightIn(min = 32.dp))
    val enabled = ready && normalizePhone(phone).length >= 10 && !requested
    Box(Modifier.fillMaxWidth().height(56.dp).clip(CircleShape).background(if (enabled || requested) Color.White else Color.White.copy(alpha = .25f))
        .tap(enabled = enabled, onClick = onRequest).rise(3, "n"), contentAlignment = Alignment.Center) {
        if (requested) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), color = C.onAccent, strokeWidth = 2.dp); Spacer(Modifier.width(10.dp))
            Text("Requesting code …", style = T.body.copy(fontWeight = FontWeight.SemiBold), color = C.onAccent)
        } else Text(if (!ready) "Starting …" else "Request code", style = T.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), color = C.onAccent)
    }
}

@Composable
private fun ColumnScope.LoginCode(code: String, err: String?, onNew: () -> Unit) {
    val ctx = LocalContext.current
    val accent = LocalAccent.current
    Spacer(Modifier.height(40.dp))
    Text("Your code", style = T.loginTitle, modifier = Modifier.rise(0, code))
    Spacer(Modifier.height(28.dp))
    // 8 Kästchen 36×52 dp, 4 + 4 mit Strich, 30 ms versetzt
    Row(Modifier.align(Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        code.forEachIndexed { i, ch ->
            if (i == 4) Box(Modifier.padding(horizontal = 6.dp).size(10.dp, 2.dp).background(C.fg3))
            val reduced = LocalReducedMotion.current
            val a = remember(code) { Animatable(if (reduced) 1f else 0f) }
            LaunchedEffect(code) { delay(30L * i); a.animateTo(1f, tween(280, easing = EaseOut)) }
            Box(Modifier.padding(horizontal = 2.5.dp).size(36.dp, 52.dp).graphicsLayer { alpha = a.value; translationY = (1 - a.value) * 16f }
                .clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = .06f)).border(1.dp, C.line2, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center) {
                Text(ch.toString(), style = T.body.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum", fontFamily = Inter))
            }
        }
    }
    Spacer(Modifier.height(18.dp))
    Glass(Modifier.align(Alignment.CenterHorizontally).height(40.dp).tap {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Code", code))
        Toast.makeText(ctx, "Code copied", Toast.LENGTH_SHORT).show()
    }.rise(2, code), CircleShape, blur = false, shadow = 0.dp) {
        Text("Copy code", style = T.body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.align(Alignment.Center).padding(horizontal = 18.dp))
    }
    Spacer(Modifier.height(28.dp))
    listOf(
        "Open WhatsApp on your phone",
        "Tap Linked devices, then Link a device",
        "Choose Link with phone number instead and enter the code",
    ).forEachIndexed { i, s ->
        Row(Modifier.padding(vertical = 7.dp).rise(3 + i, code), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(accent.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
                Text("${i + 1}", style = T.body.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = accent)
            }
            Spacer(Modifier.width(12.dp))
            Text(s, style = T.body.copy(fontSize = 15.5.sp, lineHeight = 21.sp), color = C.fg2, modifier = Modifier.padding(top = 2.dp))
        }
    }
    Spacer(Modifier.height(10.dp))
    Glass(Modifier.align(Alignment.CenterHorizontally).height(40.dp).tap {
        ctx.packageManager.getLaunchIntentForPackage("com.whatsapp")?.let { ctx.startActivity(it) } ?: Toast.makeText(ctx, "WhatsApp not found", Toast.LENGTH_SHORT).show()
    }, CircleShape, blur = false, shadow = 0.dp) {
        Text("Open WhatsApp", style = T.body.copy(fontWeight = FontWeight.Medium), color = accent, modifier = Modifier.align(Alignment.Center).padding(horizontal = 18.dp))
    }
    if (err != null) {
        Text(err, style = T.body, color = C.danger, modifier = Modifier.padding(top = 18.dp))
        Text("Request new code", style = T.body.copy(fontWeight = FontWeight.SemiBold), color = accent, modifier = Modifier.padding(top = 8.dp).tap(onClick = onNew))
    }
    Spacer(Modifier.weight(1f).heightIn(min = 24.dp))
    if (err == null) Row(Modifier.align(Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        val t = rememberInfiniteTransition(label = "w")
        val a by t.animateFloat(.35f, 1f, infiniteRepeatable(tween(900, easing = EaseInOut), RepeatMode.Reverse), label = "a")
        Box(Modifier.size(8.dp).graphicsLayer { alpha = a }.clip(CircleShape).background(accent))
        Spacer(Modifier.width(10.dp))
        Text("Waiting for confirmation …", style = T.body, color = C.fg2)
    }
}

/** Nach erfolgreicher Kopplung: Haken zeichnet sich (360 ms), Ring läuft nach außen aus (1 → 1,6, 900 ms). */
@Composable
fun LoginSuccess(onContinue: () -> Unit) {
    val accent = LocalAccent.current
    val reduced = LocalReducedMotion.current
    val draw = remember { Animatable(if (reduced) 1f else 0f) }
    val ring = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { draw.animateTo(1f, tween(360, easing = EaseOut)); ring.animateTo(1f, tween(900, easing = EaseOut)) }
    Box(Modifier.fillMaxSize().shimmerBg(accent)) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(140.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(88.dp).graphicsLayer { val s = 1f + .6f * ring.value; scaleX = s; scaleY = s; alpha = (1f - ring.value) * .8f }
                    .border(2.dp, accent, CircleShape))
                Box(Modifier.size(88.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(44.dp)) {
                        val p = Path().apply { moveTo(size.width * 5 / 24, size.height * 12.5f / 24); lineTo(size.width * 9.5f / 24, size.height * 17 / 24); lineTo(size.width * 19 / 24, size.height * 7 / 24) }
                        val seg = Path(); PathMeasure().apply { setPath(p, false); getSegment(0f, length * draw.value, seg, true) }
                        drawPath(seg, C.onAccent, style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Connected", style = T.loginTitle, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text("Loading your chats. The first time takes a few seconds.", style = T.body.copy(fontSize = 16.sp, lineHeight = 23.sp), color = C.fg2, textAlign = TextAlign.Center)
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth().height(56.dp).clip(CircleShape).background(Color.White).tap(onClick = onContinue), contentAlignment = Alignment.Center) {
                Text("Go to chats", style = T.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), color = C.onAccent)
            }
        }
    }
}
