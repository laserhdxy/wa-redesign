package dev.waremake.app.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

// ======================= Icons (Pfade aus design/entwurf.html, 24er Raster) =======================
private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r},${cy}a$r,$r 0 1,0 ${2 * r},0a$r,$r 0 1,0 ${-2 * r},0"
private fun icon(name: String, vararg d: String, sw: Float = 1.8f, fill: Boolean = false): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        d.forEach {
            addPath(addPathNodes(it), fill = if (fill) SolidColor(Color.White) else null,
                stroke = if (fill) null else SolidColor(Color.White), strokeLineWidth = sw,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
    }.build()

object Ic {
    val chats = icon("chats", "M21 11.5a8.38 8.38 0 0 1-.9 3.8 8.5 8.5 0 0 1-7.6 4.7 8.38 8.38 0 0 1-3.8-.9L3 21l1.9-5.7a8.38 8.38 0 0 1-.9-3.8 8.5 8.5 0 0 1 4.7-7.6 8.38 8.38 0 0 1 3.8-.9h.5a8.48 8.48 0 0 1 8 8v.5z")
    val groups = icon("groups", "M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2", circle(9f, 7f, 4f), "M23 21v-2a4 4 0 0 0-3-3.87", "M16 3.13a4 4 0 0 1 0 7.75")
    val calls = icon("calls", "M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.5 19.5 0 0 1-6-6 19.79 19.79 0 0 1-3.07-8.67A2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72 12.84 12.84 0 0 0 .7 2.81 2 2 0 0 1-.45 2.11L8.09 9.91a16 16 0 0 0 6 6l1.27-1.27a2 2 0 0 1 2.11-.45 12.84 12.84 0 0 0 2.81.7A2 2 0 0 1 22 16.92z")
    val status = icon("status", circle(12f, 12f, 9.5f))
    val statusDot = icon("statusDot", circle(12f, 12f, 4f), fill = true)
    val settings = icon("settings", circle(12f, 12f, 3f), "M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 0 1 0 2.83 2 2 0 0 1-2.83 0l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-2 2 2 2 0 0 1-2-2v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 0 1-2.83 0 2 2 0 0 1 0-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1-2-2 2 2 0 0 1 2-2h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 0 1 0-2.83 2 2 0 0 1 2.83 0l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 2-2 2 2 0 0 1 2 2v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 0 1 2.83 0 2 2 0 0 1 0 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 0 1 2 2 2 2 0 0 1-2 2h-.09a1.65 1.65 0 0 0-1.51 1z")
    val back = icon("back", "M15 18l-6-6 6-6", sw = 2f)
    val chev = icon("chev", "M9 18l6-6-6-6", sw = 2f)
    val plus = icon("plus", "M12 5v14M5 12h14", sw = 2f)
    val mic = icon("mic", "M12 2a3 3 0 0 1 3 3v6a3 3 0 0 1-6 0V5a3 3 0 0 1 3-3z", "M19 10v2a7 7 0 0 1-14 0v-2", "M12 19v3", sw = 2f)
    val send = icon("send", "M22 2L11 13", "M22 2l-7 20-4-9-9-4 20-7z", sw = 2f)
    val play = icon("play", "M7 4.5v15a1 1 0 0 0 1.5.86l12-7.5a1 1 0 0 0 0-1.72l-12-7.5A1 1 0 0 0 7 4.5z", fill = true)
    val pause = icon("pause", "M7.2 4h1.6a1.2 1.2 0 0 1 1.2 1.2v13.6a1.2 1.2 0 0 1-1.2 1.2H7.2A1.2 1.2 0 0 1 6 18.8V5.2A1.2 1.2 0 0 1 7.2 4z", "M15.2 4h1.6a1.2 1.2 0 0 1 1.2 1.2v13.6a1.2 1.2 0 0 1-1.2 1.2h-1.6a1.2 1.2 0 0 1-1.2-1.2V5.2A1.2 1.2 0 0 1 15.2 4z", fill = true)
    val tick = icon("tick", "M4 12.5l5 5L20 6.5", sw = 2f)
    val ticks = icon("ticks", "M1.5 12.5l4.5 4.5 9-10", "M10 16.5l.5.5 9-10", sw = 2f)
    val search = icon("search", circle(11f, 11f, 7f), "M21 21l-4.3-4.3")
    val archive = icon("archive", "M21 8v13H3V8", "M1 3h22v5H1z", "M10 12h4")
    val link = icon("link", "M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71", "M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71")
    val bell = icon("bell", "M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9", "M13.73 21a2 2 0 0 1-3.46 0")
    val wifi = icon("wifi", "M5 12.55a11 11 0 0 1 14.08 0", "M1.42 9a16 16 0 0 1 21.16 0", "M8.53 16.11a6 6 0 0 1 6.95 0", "M12 20h.01")
    val logout = icon("logout", "M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4", "M16 17l5-5-5-5", "M21 12H9")
    val drop = icon("drop", "M12 2.69l5.66 5.66a8 8 0 1 1-11.31 0z")
    val battery = icon("battery", "M3 7h15a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2z", "M23 11v2")
    val callIn = icon("in", "M17 7L7 17", "M16 17H7V8", sw = 2f)
    val callOut = icon("out", "M7 17L17 7", "M8 7h9v9", sw = 2f)
    val smile = icon("smile", circle(12f, 12f, 10f), "M8 14s1.5 2 4 2 4-2 4-2", "M9 9h.01", "M15 9h.01", sw = 2f)
    val chart = icon("chart", "M18 20V10", "M12 20V4", "M6 20v-6", sw = 2f)
    val clock = icon("clock", circle(12f, 12f, 9f), "M12 7v5l3 2", sw = 2f)
    val alert = icon("alert", circle(12f, 12f, 9.5f), "M12 7.5v5.5", "M12 16.5h.01", sw = 2.2f)
    val tack = icon("tack", "M12 17v5", "M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1z")
    val reply = icon("reply", "M9 17l-5-5 5-5", "M20 18v-2a4 4 0 0 0-4-4H4", sw = 2f)
    val copy = icon("copy", "M9 9h11a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-9a2 2 0 0 1-2-2z", "M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1")
    val bookmark = icon("bookmark", "M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z")
    val bolt = icon("bolt", "M13 2L3 14h9l-1 8 10-12h-9l1-8z")
    val close = icon("close", "M18 6L6 18", "M6 6l12 12", sw = 2f)
    val folder = icon("folder", "M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z")
    val bellOff = icon("belloff", "M13.73 21a2 2 0 0 1-3.46 0", "M18.63 13A17.89 17.89 0 0 1 18 8", "M6.26 6.26A5.86 5.86 0 0 0 6 8c0 7-3 9-3 9h14", "M18 8a6 6 0 0 0-9.33-5", "M1 1l22 22")
    val keyboard = icon("keyboard", "M4 5h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z", "M6 9h.01M10 9h.01M14 9h.01M18 9h.01M8 13h8")
    val check = icon("check", "M5 12.5l4.5 4.5L19 7", sw = 2.4f)
    val image = icon("image", "M6 3h12a3 3 0 0 1 3 3v12a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V6a3 3 0 0 1 3-3z", circle(8.5f, 8.5f, 1.5f), "M21 15l-5-5L5 21")
    val camera = icon("camera", "M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2z", circle(12f, 13f, 4f))
    val file = icon("file", "M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z", "M14 2v6h6")
    val pin = icon("pin", "M21 10c0 7-9 13-9 13s-9-6-9-13a9 9 0 0 1 18 0z", circle(12f, 10f, 3f))
}

// ======================= Profilbild: Squircle 30 % (Personen UND Gruppen) =======================
val AvatarShape = RoundedCornerShape(30)

private val bmpCache = LruCache<String, ImageBitmap>(200)
private val hueCache = LruCache<String, Float>(400)

fun nameHue(name: String): Float = (abs(name.hashCode()) % 360).toFloat()

/** Farbton für den Chat-Hintergrund: dominante Farbe des Profilbilds (vibrant → muted → dominant), sonst Hash des Namens. */
suspend fun avatarHue(path: String?, name: String): Float {
    if (path == null) return nameHue(name)
    hueCache.get(path)?.let { return it }
    return withContext(Dispatchers.Default) {
        val b = runCatching { BitmapFactory.decodeFile(path) }.getOrNull() ?: return@withContext nameHue(name)
        val p = Palette.from(b).generate()
        val sw = p.vibrantSwatch ?: p.mutedSwatch ?: p.dominantSwatch
        val h = sw?.hsl?.get(0) ?: nameHue(name)
        hueCache.put(path, h); h
    }
}

fun hsl(h: Float, s: Float, l: Float, a: Float = 1f) = Color.hsl(h.coerceIn(0f, 359.9f), s, l, a)

fun preloadAvatar(path: String?) {
    if (path == null || bmpCache.get(path) != null) return
    runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()?.let { bmpCache.put(path, it) }
}

@Composable
fun Avatar(path: String?, name: String, size: Dp, modifier: Modifier = Modifier, tint: Color? = null) {
    // synchron aus dem Speicher-Cache bzw. direkt dekodieren (96-px-JPG, < 1 ms) → nie ein Platzhalter-Blitz
    val bmp = remember(path) {
        path?.let { p -> bmpCache.get(p) ?: runCatching { BitmapFactory.decodeFile(p)?.asImageBitmap() }.getOrNull()?.also { bmpCache.put(p, it) } }
    }
    val m = modifier.size(size).clip(AvatarShape)
    if (bmp != null) Image(bmp, null, m, contentScale = ContentScale.Crop)
    else {
        Box(m.background(Color.Black), contentAlignment = Alignment.Center) {
            Text(name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", color = tint ?: LocalAccent.current,
                fontFamily = DmSans, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.36f).sp)
        }
    }
}

// ======================= Kleinteile =======================
@Composable
fun UnreadDot() {
    val accent = LocalAccent.current
    val reduced = LocalReducedMotion.current
    val t = rememberInfiniteTransition(label = "dot")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = EaseInOut), RepeatMode.Reverse), label = "p")
    val k = if (reduced) 0f else p
    Box(Modifier.size(22.dp).drawBehind {
        val r = 5.dp.toPx() * (1f - 0.28f * k)
        val a = 1f - 0.35f * k
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = .55f * a), Color.Transparent), center, 11.dp.toPx()), 11.dp.toPx())
        drawCircle(accent.copy(alpha = a), r)
    })
}

@Composable
fun SectionLabel(text: String) {
    Text(text.uppercase(), style = T.label, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp))
}

@Composable
fun SkeletonRow(widthFrac: Float) {
    val t = rememberInfiniteTransition(label = "sk")
    val a by t.animateFloat(0.05f, 0.11f, infiniteRepeatable(tween(900, easing = EaseInOut), RepeatMode.Reverse), label = "a")
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(58.dp).clip(AvatarShape).background(Color.White.copy(alpha = a)))
        Spacer(Modifier.width(16.dp))
        Box(Modifier.fillMaxWidth(widthFrac).height(14.dp).clip(RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = a)))
    }
}

@Composable
fun GlassIconButton(icon: ImageVector, size: Dp = 44.dp, desc: String, onClick: () -> Unit) {
    Glass(Modifier.size(size).tap(onClick = onClick), CircleShape) {
        Icon(icon, desc, tint = C.fg, modifier = Modifier.align(Alignment.Center).size(20.dp))
    }
}

/** „● Verbunden“-Pill mit echtem Verbindungsstatus. */
@Composable
fun ConnectionPill(state: String?, onRetry: () -> Unit) {
    val (col, txt) = when (state) {
        "open" -> C.ok to "Connected"
        "connecting", "pairing" -> C.amber to "Connecting …"
        "closed" -> C.danger to "Disconnected"
        "crashed" -> C.danger to "Stopped"
        else -> C.amber to "Starting …"
    }
    val clickable = state == "closed" || state == "crashed"
    Glass(Modifier.height(34.dp).then(if (clickable) Modifier.tap(onClick = onRetry) else Modifier), CircleShape, blur = false, shadow = 0.dp) {
        Row(Modifier.align(Alignment.Center).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(col))
            Spacer(Modifier.width(8.dp))
            Text(txt, style = T.body.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = C.fg2)
        }
    }
}

/** Schalter: Knopf gleitet 240 ms easeInOut und wird unterwegs ~12 % breiter. */
@Composable
fun Toggle(on: Boolean, onChange: (Boolean) -> Unit) {
    val accent = LocalAccent.current
    val p by animateFloatAsState(if (on) 1f else 0f, tween(240, easing = EaseInOut), label = "tog")
    val stretch = 1f + 0.12f * (4 * p * (1 - p))
    Box(Modifier.size(50.dp, 30.dp).clip(CircleShape).background(lerp(Color.White.copy(alpha = .14f), accent, p)).tap { onChange(!on) }) {
        val knobW = 24.dp * stretch
        Box(Modifier.padding(3.dp).offset(x = (44.dp - knobW) * p).size(knobW, 24.dp).clip(CircleShape).background(if (on) C.onAccent else Color.White))
    }
}

@Composable
fun AppSlider(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val accent = LocalAccent.current
    Slider(value, onChange, valueRange = range, colors = SliderDefaults.colors(
        thumbColor = Color.White, activeTrackColor = accent, inactiveTrackColor = Color.White.copy(alpha = .14f),
        activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent))
}

/** Kleine Pill mittig (Datum, Hinweise). */
@Composable
fun SystemPill(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(text, style = T.meta.copy(color = C.fg2), modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = .28f)).padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

/** Wellenform: ~30 Balken, gespielt weiß, Rest Weiß @ 32 %. */
@Composable
fun Waveform(levels: FloatArray, progress: Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val n = levels.size
        val gap = 2.dp.toPx()
        val bw = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val h = (size.height * (0.18f + 0.82f * levels[i])).coerceAtLeast(3.dp.toPx())
            val x = i * (bw + gap)
            drawRoundRect(if ((i + 0.5f) / n <= progress) Color.White else Color.White.copy(alpha = .32f),
                topLeft = androidx.compose.ui.geometry.Offset(x, (size.height - h) / 2), size = androidx.compose.ui.geometry.Size(bw, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(bw / 2))
        }
    }
}

/** 64 Werte (Base64, 0–100) → 30 Balken 0..1. Ohne Daten: stabile Pseudo-Wellenform aus der ID. */
fun waveLevels(b64: String?, seed: String, bars: Int = 30): FloatArray {
    val raw = b64?.let { runCatching { android.util.Base64.decode(it, android.util.Base64.DEFAULT) }.getOrNull() }
    if (raw != null && raw.isNotEmpty()) {
        val v = FloatArray(bars) { i ->
            val a = i * raw.size / bars; val e = ((i + 1) * raw.size / bars).coerceAtLeast(a + 1)
            (a until e).maxOf { (raw[it].toInt() and 0xff) }.toFloat()
        }
        val max = v.maxOrNull()?.takeIf { it > 0 } ?: 1f
        return FloatArray(bars) { v[it] / max }
    }
    var x = seed.hashCode().toLong()
    return FloatArray(bars) { x = (x * 1103515245 + 12345) and 0x7fffffff; 0.25f + 0.75f * ((x % 1000) / 1000f) }
}

// ======================= DB-Abfragen =======================
/** Einmal-Abfrage, die bei jeder DB-Änderung (DbVersion, Broadcast aus :node) und Schlüsseländerung neu läuft. Alter Wert bleibt bis zum neuen stehen. */
@Composable
fun <T> dbQuery(initial: T, vararg keys: Any?, q: suspend () -> T): State<T> {
    val ver by dev.waremake.app.data.DbVersion.v.collectAsState()
    return produceState(initial, ver, *keys) { value = withContext(Dispatchers.IO) { q() } }
}
