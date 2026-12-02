@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package dev.waremake.app.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeChild
import dev.waremake.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// ======================= Farben (SPEC §2) =======================
object C {
    val bg = Color(0xFF0A0B0D)
    val fg = Color(0xFFF3F4F6)
    val fg2 = fg.copy(alpha = 0.66f)
    val fg3 = fg.copy(alpha = 0.52f)
    val line = Color.White.copy(alpha = 0.08f)
    val line2 = Color.White.copy(alpha = 0.13f)
    val onAccent = Color(0xFF0B0C0E)
    val ok = Color(0xFF5AD17F)
    val danger = Color(0xFFFF7A7A)
    val amber = Color(0xFFFFC56B)
    val bubbleThem = Color.White.copy(alpha = 0.08f)
    val card = Color.White.copy(alpha = 0.045f)
    val glassTint = Color(38, 40, 46)
    fun bubbleMe(accent: Color) = lerp(Color(0xFF16181C), accent, 0.30f)
}

val ACCENTS = listOf(
    "Mint" to Color(0xFF7FE3B6), "Ice" to Color(0xFF8EC5FF), "Amethyst" to Color(0xFFC3A2FF),
    "Coral" to Color(0xFFFF9D86), "Sun" to Color(0xFFFFD36E), "Mono" to Color(0xFFE9EAEC),
)

// ======================= Schrift (SPEC §3) =======================
private fun inter(w: Int) = Font(R.font.inter, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val Inter = FontFamily(inter(400), inter(500), inter(600), inter(700))
// DM Sans (variabel, opsz 9–40): Fließtext. Kein tnum → Zeiten/Zahlen bleiben in Inter.
private fun dm(w: Int) = Font(R.font.dm_sans, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.Setting("opsz", 14f)))
val DmSans = FontFamily(dm(400), dm(500), dm(600), dm(700))
val Jakarta = FontFamily(Font(R.font.jakarta, FontWeight.ExtraBold, variationSettings = FontVariation.Settings(FontVariation.weight(800))))

object T {
    val h1 = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, letterSpacing = (-0.02).em, lineHeight = 37.sp, color = C.fg)
    val loginTitle = h1.copy(fontSize = 38.sp, lineHeight = 42.sp)
    val body = TextStyle(fontFamily = DmSans, fontSize = 15.sp, color = C.fg)
    val msg = TextStyle(fontFamily = DmSans, fontSize = 15.sp, lineHeight = (15 * 1.4).sp, color = C.fg)
    val meta = TextStyle(fontFamily = Inter, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.fg3, fontFeatureSettings = "tnum")
    val label = TextStyle(fontFamily = DmSans, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.08.em, color = C.fg3)
    val nav = TextStyle(fontFamily = DmSans, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
}

// ======================= Bewegung (SPEC §7) =======================
val EaseOut = CubicBezierEasing(.23f, 1f, .32f, 1f)
val EaseIn = CubicBezierEasing(.5f, 0f, .75f, 0f)
val EaseInOut = CubicBezierEasing(.65f, 0f, .35f, 1f)
const val ENTER_MS = 240
const val EXIT_MS = 190

/** „Animationen aus“ in den Systemeinstellungen → keine Deko-Animationen. */
val LocalReducedMotion = staticCompositionLocalOf { false }
fun reducedMotion(ctx: Context): Boolean =
    runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

/** Klick mit Drück-Skalierung 0,97 (140 ms easeOut), ohne Ripple. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.tap(enabled: Boolean = true, scaleTo: Float = 0.97f, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val sc by animateFloatAsState(if (pressed && !reduced) scaleTo else 1f, tween(140, easing = EaseOut), label = "press")
    val g = this.graphicsLayer { scaleX = sc; scaleY = sc }
    if (onLong == null) g.clickable(src, null, enabled = enabled, onClick = onClick)
    else g.then(Modifier.combinedClickable(src, null, enabled = enabled, onLongClick = onLong, onClick = onClick))
}

// ======================= Einstellungen (DataStore, nur UI-Prozess) =======================
private val Context.store by preferencesDataStore("settings")

object Prefs {
    val accent = MutableStateFlow(ACCENTS[0].second)
    val glassAlpha = MutableStateFlow(0.15f)
    val glassBlur = MutableStateFlow(22f)
    val chatGradient = MutableStateFlow(true)
    val softKeyboard = MutableStateFlow(true)
    val timeInBubble = MutableStateFlow(false)
    private val kTb = booleanPreferencesKey("timeInBubble")
    val voiceSpeed = MutableStateFlow(1f)
    val quickReplies = MutableStateFlow(listOf("On my way", "I'll call you later", "Thank you!", "👍"))
    private val kSk = booleanPreferencesKey("softKeyboard"); private val kVs = floatPreferencesKey("voiceSpeed")
    private val kQr = androidx.datastore.preferences.core.stringPreferencesKey("quickReplies")
    private val kA = longPreferencesKey("accent"); private val kGa = floatPreferencesKey("glassAlpha")
    private val kGb = floatPreferencesKey("glassBlur"); private val kGr = booleanPreferencesKey("chatGradient")
    // Customize
    val appName = MutableStateFlow("WA Redesign")
    private val kAn = androidx.datastore.preferences.core.stringPreferencesKey("appName")
    fun setAppName(v: String) { appName.value = v; io.launch { app.store.edit { it[kAn] = v } } }
    val textScale = MutableStateFlow(1f)
    val bubbleRadius = MutableStateFlow(20f)
    val chatBg = MutableStateFlow<String?>(null)          // path of a custom chat background image
    val chatBgDim = MutableStateFlow(0.55f)
    val hiddenTabs = MutableStateFlow<Set<String>>(emptySet())
    val lastUpdateCheck = MutableStateFlow(0L)
    val skippedUpdate = MutableStateFlow<String?>(null)
    private val kTs = floatPreferencesKey("textScale"); private val kBr = floatPreferencesKey("bubbleRadius")
    private val kBg = androidx.datastore.preferences.core.stringPreferencesKey("chatBg"); private val kBd = floatPreferencesKey("chatBgDim")
    private val kHt = androidx.datastore.preferences.core.stringPreferencesKey("hiddenTabs")
    private val kLu = longPreferencesKey("lastUpdateCheck"); private val kSu = androidx.datastore.preferences.core.stringPreferencesKey("skippedUpdate")
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context

    fun init(ctx: Context) {
        app = ctx.applicationContext
        io.launch {
            val p = app.store.data.first()
            p[kA]?.let { accent.value = Color(it.toInt()) }
            p[kGa]?.let { glassAlpha.value = it }
            p[kGb]?.let { glassBlur.value = it }
            p[kGr]?.let { chatGradient.value = it }
            p[kSk]?.let { softKeyboard.value = it }
            p[kTb]?.let { timeInBubble.value = it }
            p[kVs]?.let { voiceSpeed.value = it }
            p[kQr]?.let { quickReplies.value = it.split('').filter { s -> s.isNotBlank() } }
            p[kAn]?.let { appName.value = it }
            p[kTs]?.let { textScale.value = it }; p[kBr]?.let { bubbleRadius.value = it }
            p[kBg]?.let { chatBg.value = it.ifEmpty { null } }; p[kBd]?.let { chatBgDim.value = it }
            p[kHt]?.let { hiddenTabs.value = it.split(',').filter { s -> s.isNotBlank() }.toSet() }
            p[kLu]?.let { lastUpdateCheck.value = it }; p[kSu]?.let { skippedUpdate.value = it }
        }
    }
    fun setAccent(c: Color) { accent.value = c; io.launch { app.store.edit { it[kA] = c.toArgb().toLong() } } }
    fun setGlassAlpha(v: Float) { glassAlpha.value = v; io.launch { app.store.edit { it[kGa] = v } } }
    fun setGlassBlur(v: Float) { glassBlur.value = v; io.launch { app.store.edit { it[kGb] = v } } }
    fun setTimeInBubble(v: Boolean) { timeInBubble.value = v; io.launch { app.store.edit { it[kTb] = v } } }
    fun setSoftKeyboard(v: Boolean) { softKeyboard.value = v; io.launch { app.store.edit { it[kSk] = v } } }
    fun setVoiceSpeed(v: Float) { voiceSpeed.value = v; io.launch { app.store.edit { it[kVs] = v } } }
    fun setQuickReplies(v: List<String>) { quickReplies.value = v; io.launch { app.store.edit { it[kQr] = v.joinToString("") } } }
    fun setTextScale(v: Float) { textScale.value = v; io.launch { app.store.edit { it[kTs] = v } } }
    fun setBubbleRadius(v: Float) { bubbleRadius.value = v; io.launch { app.store.edit { it[kBr] = v } } }
    fun setChatBg(v: String?) { chatBg.value = v; io.launch { app.store.edit { it[kBg] = v ?: "" } } }
    fun setChatBgDim(v: Float) { chatBgDim.value = v; io.launch { app.store.edit { it[kBd] = v } } }
    fun setHiddenTabs(v: Set<String>) { hiddenTabs.value = v; io.launch { app.store.edit { it[kHt] = v.joinToString(",") } } }
    fun setLastUpdateCheck(v: Long) { lastUpdateCheck.value = v; io.launch { app.store.edit { it[kLu] = v } } }
    fun setSkippedUpdate(v: String) { skippedUpdate.value = v; io.launch { app.store.edit { it[kSu] = v } } }
    fun setChatGradient(v: Boolean) { chatGradient.value = v; io.launch { app.store.edit { it[kGr] = v } } }
}

val LocalAccent = compositionLocalOf { ACCENTS[0].second }

// ======================= Glas (SPEC §5) =======================
val LocalHaze = compositionLocalOf<HazeState?> { null }

@Composable
fun glassStyle(minAlpha: Float = 0f): HazeStyle {
    val a by Prefs.glassAlpha.collectAsState()
    val b by Prefs.glassBlur.collectAsState()
    return HazeStyle(backgroundColor = C.bg, tint = HazeTint(C.glassTint.copy(alpha = maxOf(a, minAlpha))), blurRadius = b.dp, noiseFactor = 0f)
}

/**
 * Schwebende Glasfläche: Hintergrund-Blur (Haze) + Tönung + 1-dp-Rand + Lichtkante oben + Schatten.
 * Ohne HazeState (z. B. innerhalb der Quelle) nur Tönung.
 */
@Composable
fun Glass(modifier: Modifier = Modifier, shape: Shape, minAlpha: Float = 0f, shadow: Dp = 14.dp, blur: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    val haze = if (blur) LocalHaze.current else null
    val a by Prefs.glassAlpha.collectAsState()
    var m = modifier
    if (shadow > 0.dp) m = m.shadow(shadow, shape, clip = false, ambientColor = Color.Black.copy(alpha = .35f), spotColor = Color.Black.copy(alpha = .35f))
    m = m.clip(shape)
    m = if (haze != null) m.hazeChild(haze, shape, glassStyle(minAlpha))
    else m.drawWithContent { drawRect(C.glassTint.copy(alpha = maxOf(a, minAlpha) + 0.25f)); drawContent() }
    m = m.border(1.dp, C.line2, shape).drawWithContent {
        drawContent()
        drawLine(Color.White.copy(alpha = .07f), Offset(size.height / 2, 1.dp.toPx()), Offset(size.width - size.height / 2, 1.dp.toPx()), 1.dp.toPx())
    }
    Box(m, content = content)
}

/** Demo mode flag (hidden switch: tap the version 7×). Plain SharedPreferences so it is known synchronously at start. */
object Demo {
    val on = MutableStateFlow(false)
    fun init(ctx: Context) { on.value = ctx.getSharedPreferences("demo", Context.MODE_PRIVATE).getBoolean("on", false) }
    fun set(ctx: Context, v: Boolean) { ctx.getSharedPreferences("demo", Context.MODE_PRIVATE).edit().putBoolean("on", v).apply(); on.value = v }
}
