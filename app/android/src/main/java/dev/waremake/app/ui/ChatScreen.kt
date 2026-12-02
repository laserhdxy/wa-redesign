package dev.waremake.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import dev.waremake.app.Cmd
import dev.waremake.app.Fmt
import dev.waremake.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun ChatScreen(jid: String, kv: Map<String, String?>, dao: WaDao, link: ServiceLink, focusId: String? = null, onInfo: () -> Unit = {}, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val accent = LocalAccent.current
    val me = kv["me"]
    val chat by dbQuery<ChatRow?>(null, jid) { dao.chatOnce(jid) }
    val msgs by dbQuery<List<MessageRow>?>(null, jid, focusId) { dao.messages(jid, if (focusId != null) 5000 else 500) }
    val reacts by dbQuery<Map<String, List<ReactionEntity>>>(emptyMap(), jid) { dao.reactionsFor(jid).groupBy { it.msgId } }
    val savedIds by dbQuery<Set<String>>(emptySet(), jid) { dao.savedIds().toSet() }
    var replyTo by remember(jid) { mutableStateOf<MessageRow?>(null) }
    val receipts by dbQuery<Map<String, List<ReceiptEntity>>>(emptyMap(), jid) { if (jid.endsWith("@g.us")) dao.receiptsFor(jid).groupBy { it.msgId } else emptyMap() }
    val memberInfo by produceState<Pair<Map<String, String>, Map<String, String>>>(emptyMap<String, String>() to emptyMap(), jid) { value = withContext(Dispatchers.IO) {
        if (!jid.endsWith("@g.us")) emptyMap<String, String>() to emptyMap()
        else dao.allContacts().associate { it.jid to (it.name ?: it.notify ?: it.verified ?: Fmt.phone(it.jid)).lowercase() } to
            dao.avatarPaths().associate { it.jid to (it.avatarPath ?: "") }
    } }
    val tib by Prefs.timeInBubble.collectAsState()
    val groupSize = remember(chat?.chat?.members) { chat?.chat?.members?.let { runCatching { org.json.JSONArray(it).length() }.getOrNull() } ?: 0 }
    var detailId by remember(jid) { mutableStateOf<String?>(null) }
    var menuFor by remember(jid) { mutableStateOf<MessageRow?>(null) }
    val uiScope = rememberCoroutineScope()
    val heart: (MessageEntity) -> Unit = { m ->
        val mine = reacts[m.id]?.firstOrNull { it.sender == "me" }?.emoji
        link.send(Cmd.REACT) { putString("id", m.id); putString("emoji", if (mine == "❤️") "" else "❤️") }
    }
    val title = displayName(chat, jid, me)
    val isGroup = jid.endsWith("@g.us")
    val player = remember { VoicePlayer().also { it.speed = Prefs.voiceSpeed.value } }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(jid) { if (!isGroup) link.send(Cmd.PRESENCE) { putString("jid", jid) } }

    // Chat-Hintergrund: Farbton aus dem Profilbild (Palette), sonst aus dem Namen
    val gradOn by Prefs.chatGradient.collectAsState()
    val bgPath by Prefs.chatBg.collectAsState()
    val bgDim by Prefs.chatBgDim.collectAsState()
    val bgImg = remember(bgPath) { bgPath?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() } }
    val hue by produceState(nameHue(title), chat?.chat?.avatarPath) { value = avatarHue(chat?.chat?.avatarPath, title) }

    // Welche Nachrichten waren beim Öffnen schon da? (für Eintritts-Animationen)
    val initial = remember(jid) { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(msgs) { if (initial.value == null && msgs != null) initial.value = msgs!!.map { it.msg.id }.toSet() }

    val haze = remember { HazeState() }
    val listState = rememberLazyListState()
    val newest = msgs?.firstOrNull()?.msg?.id
    LaunchedEffect(newest) { if (newest != null && focusId == null && listState.firstVisibleItemIndex <= 3) listState.animateScrollToItem(0) }
    // Sprung zur Nachricht (Suche)
    var flash by remember(jid) { mutableStateOf<String?>(null) }
    LaunchedEffect(focusId, msgs != null) {
        val i = msgs?.indexOfFirst { it.msg.id == focusId } ?: -1
        if (focusId != null && i >= 0) { listState.scrollToItem(i, -300); flash = focusId; delay(1600); flash = null }
    }

    // Tastatur: Eingabeleiste folgt der Tastatur direkt, die Liste weich (Feder) hinterher → neueste Nachricht bleibt sichtbar
    val density = LocalDensity.current
    val soft by Prefs.softKeyboard.collectAsState()
    val rawLift = (WindowInsets.ime.getBottom(density) - WindowInsets.navigationBars.getBottom(density)).coerceAtLeast(0).toFloat()
    val springLift by animateFloatAsState(rawLift, spring(dampingRatio = .82f, stiffness = 260f), label = "ime")
    val lift = if (soft && !LocalReducedMotion.current) springLift else rawLift
    val liftDp = with(density) { lift.toDp() }

    Box(Modifier.fillMaxSize().background(C.bg)) {
        Box(Modifier.fillMaxSize().haze(haze).drawBehind {
            drawRect(C.bg)
            if (bgImg != null) {
                // own background image: center-crop + dimming so bubbles stay readable
                val sc = maxOf(size.width / bgImg.width, size.height / bgImg.height)
                val w = (bgImg.width * sc).toInt(); val h = (bgImg.height * sc).toInt()
                drawImage(bgImg, dstOffset = androidx.compose.ui.unit.IntOffset(((size.width - w) / 2).toInt(), ((size.height - h) / 2).toInt()),
                    dstSize = androidx.compose.ui.unit.IntSize(w, h))
                drawRect(C.bg.copy(alpha = bgDim))
            } else if (gradOn) {
                drawRect(Brush.verticalGradient(0f to hsl(hue, .40f, .17f), 0.62f to C.bg))
                val r = size.width * 0.65f            // 130 % × 55 % → rx = 0,65 w, ry = 0,275 h
                scale(1f, (size.height * .275f) / r, pivot = Offset(size.width / 2, 0f)) {
                    drawCircle(Brush.radialGradient(listOf(hsl(hue, .65f, .40f, .95f), Color.Transparent), Offset(size.width / 2, 0f), r), r, Offset(size.width / 2, 0f))
                }
            }
        }) {
            val list = msgs.orEmpty()
            val bl = remember(list) { blocks(list) }
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), state = listState, reverseLayout = true,
                contentPadding = PaddingValues(top = 130.dp, bottom = 100.dp + liftDp + if (replyTo != null) 56.dp else 0.dp)) {
                items(list.size, key = { list[it].msg.id }, contentType = { list[it].msg.kind }) { i ->
                    val r = list[i]; val m = r.msg
                    val older = list.getOrNull(i + 1)?.msg
                    val newDay = older == null || Fmt.day(older.ts) != Fmt.day(m.ts)
                    val newHead = bl.head[i]
                    val init = initial.value
                    val isNew = init != null && m.id !in init
                    Column(Modifier.messageEnter(m, i, isNew, init != null)) {
                        if (newDay) SystemPill(Fmt.day(m.ts))
                        if (newHead && !(tib && (m.fromMe || !isGroup)))
                            MessageHeader(r, isGroup, isNew, m.id in savedIds, bl.status[i], i == bl.latestOwnHead, !tib,
                                memberInfo.second[m.senderJid]?.takeIf { it.isNotEmpty() }, readFraction(m, receipts, groupSize, me)) { link.send(Cmd.RESEND) { putString("id", bl.errId[i]) } }
                        run {
                            Bubble(r, player, link, flash == m.id, reacts[m.id].orEmpty(),
                                onDouble = { heart(m) }, onLong = { menuFor = r }, onTap = { detailId = if (detailId == m.id) null else m.id },
                                timeInBubble = tib, detail = if (detailId == m.id) detailText(m, isGroup, receipts[m.id].orEmpty(), memberInfo.first, me) else null,
                                readFrac = readFraction(m, receipts, groupSize, me))
                        }
                    }
                }
            }
        }
        CompositionLocalProvider(LocalHaze provides haze) {
            // schwebender Kopf
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassIconButton(Ic.back, desc = "Back", onClick = onBack)
                Spacer(Modifier.width(8.dp))
                Glass(Modifier.weight(1f).height(52.dp).clip(CircleShape).pointerInput(Unit) { detectTapGestures(onTap = { onInfo() }) }, CircleShape) {
                    Row(Modifier.fillMaxSize().padding(start = 6.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(chat?.chat?.avatarPath, title, 40.dp, Modifier.sharedAvatar(jid))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(title, style = T.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sub = subtitle(kv, jid, chat)
                            if (sub != null) Text(sub, style = T.body.copy(fontSize = 12.5.sp), color = C.fg2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                GlassIconButton(Ic.calls, desc = "Call") { soon(ctx, "Calling") }
            }
            InputBar(jid, link, ctx, Modifier.align(Alignment.BottomCenter), replyTo, isGroup, me, dao) { replyTo = null }
        }
        MessageMenu(menuFor, reacts, savedIds, onDismiss = { menuFor = null },
            onReact = { m, e -> link.send(Cmd.REACT) { putString("id", m.id); putString("emoji", e) } },
            onReply = { replyTo = it },
            onSave = { m, on -> uiScope.launch(Dispatchers.IO) { if (on) dao.save(SavedEntity(m.id, System.currentTimeMillis())) else dao.unsave(m.id); DbVersion.v.value++ }
                Toast.makeText(ctx, if (on) "Added to “Read later”" else "Removed from “Read later”", Toast.LENGTH_SHORT).show() },
            onCopy = { t -> (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Message", t)) })
    }
}

private fun subtitle(kv: Map<String, String?>, jid: String, chat: ChatRow?): String? {
    if (jid.endsWith("@g.us")) {
        val n = chat?.chat?.members?.let { runCatching { org.json.JSONArray(it).length() }.getOrNull() }
        return n?.let { "$it members" }
    }
    val p = kv["presence:$jid"]?.split('|') ?: return null
    val st = p.getOrNull(0); val last = p.getOrNull(1)?.toLongOrNull() ?: 0; val at = p.getOrNull(2)?.toLongOrNull() ?: 0
    val age = System.currentTimeMillis() - at
    return when {
        st == "composing" && age < 30_000 -> "typing …"
        st == "recording" && age < 30_000 -> "recording …"
        st == "available" && age < 10 * 60_000 -> "online"
        last > 0 -> "last seen " + Fmt.time(last) + if (Fmt.time(last).contains(':')) "" else ", " + Fmt.clock(last)
        else -> null
    }
}

/** Chat öffnen: die letzten 10 versetzt (28 ms). Gesendete Nachricht kommt aus Richtung Senden-Knopf. */
@Composable
private fun Modifier.messageEnter(m: MessageEntity, index: Int, isNew: Boolean, ready: Boolean): Modifier {
    val reduced = LocalReducedMotion.current
    val animate = !reduced && ready && (isNew || index < 10)
    val a = remember(m.id) { Animatable(if (animate || !ready) 0f else 1f) }
    LaunchedEffect(m.id, ready) {
        if (!ready) return@LaunchedEffect
        if (!animate) { a.snapTo(1f); return@LaunchedEffect }
        if (!isNew) delay(28L * index)
        a.animateTo(1f, tween(if (isNew) 260 else 280, easing = EaseOut))
    }
    val d = LocalDensity.current
    val sent = isNew && m.fromMe
    return graphicsLayer {
        alpha = a.value
        val k = 1 - a.value
        if (sent) { scaleX = 1 - .05f * k; scaleY = scaleX; translationX = with(d) { 10.dp.toPx() } * k; translationY = with(d) { 14.dp.toPx() } * k; transformOrigin = TransformOrigin(1f, 1f) }
        else translationY = with(d) { 8.dp.toPx() } * k
    }
}

/** Block-Aufteilung: Kopfzeile nur bei Wechsel von Absender, Tag oder Minute. status = schlechtester Status im Block (−1 Fehler, 1 ausstehend). */
private class Blocks(val head: BooleanArray, val status: IntArray, val errId: Array<String?>, val latestOwnHead: Int)

private fun blocks(list: List<MessageRow>): Blocks {
    val n = list.size
    val head = BooleanArray(n); val status = IntArray(n); val err = arrayOfNulls<String>(n)
    val now = System.currentTimeMillis() / 1000
    for (i in 0 until n) {
        val m = list[i].msg; val o = list.getOrNull(i + 1)?.msg
        head[i] = o == null || Fmt.day(o.ts) != Fmt.day(m.ts) || o.fromMe != m.fromMe || o.senderJid != m.senderJid || o.ts / 60 != m.ts / 60
    }
    var i = n - 1
    while (i >= 0) {           // Block = Kopf i und alle neueren bis vor den nächsten Kopf
        if (head[i]) {
            var st = Int.MAX_VALUE; var j = i
            while (j >= 0 && (j == i || !head[j])) {
                val m = list[j].msg
                val s = if (m.status == 1 && now - m.ts > 90) -1 else m.status
                if (s == -1 && err[i] == null) err[i] = m.id
                st = if (s == -1 || st == -1) -1 else minOf(st, s)
                j--
            }
            status[i] = st
        }
        i--
    }
    val f = list.indexOfFirst { it.msg.fromMe }
    var lh = -1
    if (f >= 0) { var k = f; while (k < n && !head[k]) k++; lh = k }
    return Blocks(head, status, err, lh)
}

/** Gruppen: Anteil der anderen Mitglieder, die gelesen haben (für den Lesestrich). */
private fun readFraction(m: MessageEntity, receipts: Map<String, List<ReceiptEntity>>, groupSize: Int, me: String?): Float {
    if (!m.fromMe || groupSize < 2) return 0f
    val n = receipts[m.id]?.count { it.user != me && it.read > 0 } ?: return 0f
    return n.toFloat() / (groupSize - 1)
}

private val NAME_HUES = floatArrayOf(0f, 28f, 48f, 95f, 150f, 178f, 200f, 228f, 268f, 312f)
/** Feste Namensfarbe pro Mitglied (Hash der Nummer), 10 Töne, hell genug für Kontrast auf dunklem Grund. */
fun memberColor(jid: String?): Color {
    val k = jid?.substringBefore('@')?.filter { it.isDigit() }?.ifEmpty { jid } ?: "?"
    return hsl(NAME_HUES[abs(k.hashCode()) % NAME_HUES.size], .75f, .72f)
}

private fun detailText(m: MessageEntity, isGroup: Boolean, rs: List<ReceiptEntity>, names: Map<String, String>, me: String?): String {
    val t = java.text.SimpleDateFormat("EEEE, MMMM d, yyyy · h:mm:ss a", java.util.Locale.US).format(java.util.Date(m.ts * 1000))
    if (!isGroup || !m.fromMe) return t
    val others = rs.filter { it.user != me }
    fun nm(j: String) = names[j] ?: Fmt.phone(j)
    val read = others.filter { it.read > 0 }.sortedBy { it.read }.map { nm(it.user) + " " + Fmt.clock(it.read) }
    val del = others.filter { it.read == 0L && it.delivered > 0 }.map { nm(it.user) }
    return buildString {
        append(t)
        if (read.isNotEmpty()) append("\nRead by: ").append(read.joinToString(", "))
        if (del.isNotEmpty()) append("\nDelivered: ").append(del.joinToString(", "))
        if (read.isEmpty() && del.isEmpty()) append("\nNo read receipt yet")
    }
}

/** Lesestatus ohne Haken (Variante A): Unterstrich unter der Zeit, der sich füllt.
 *  ausstehend = gepunktet/leise, gesendet = ⅓, zugestellt = ⅔, gelesen = voll in Akzent.
 *  Gruppen: grauer Strich + Akzentanteil = Anteil der Leser (readFrac). Fehler = rote Welle. */
@Composable
private fun ReadLine(status: Int, readFrac: Float, prominent: Boolean, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    val reduced = LocalReducedMotion.current
    val fill = when { status == -1 || status == 1 -> 0f; status >= 4 -> 1f; status == 3 -> 2f / 3f; else -> 1f / 3f }
    val acc = if (status >= 4) 1f else readFrac.coerceIn(0f, 1f)
    val spec = if (reduced) snap<Float>() else tween<Float>(420, easing = EaseOut)
    val f by animateFloatAsState(fill, spec, label = "fill")
    val a by animateFloatAsState(acc, spec, label = "acc")
    val alpha = if (prominent || status == -1) 1f else .55f
    val grey = C.fg3
    Box(modifier.fillMaxWidth().height(4.dp).drawBehind {
        val y = size.height / 2
        val w = if (prominent) 2.dp.toPx() else 1.5.dp.toPx()
        when (status) {
            -1 -> {   // rote Welle
                val p = Path(); var x = 0f; p.moveTo(0f, y)
                while (x < size.width) { p.quadraticTo(x + 3.dp.toPx(), y - 3.dp.toPx(), x + 6.dp.toPx(), y); p.quadraticTo(x + 9.dp.toPx(), y + 3.dp.toPx(), x + 12.dp.toPx(), y); x += 12.dp.toPx() }
                drawPath(p, C.danger, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
            }
            1 -> drawLine(grey.copy(alpha = .35f * alpha), Offset(0f, y), Offset(size.width, y), w, StrokeCap.Round,
                PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx())))
            else -> {
                if (a > 0f && f < 1f) drawLine(grey.copy(alpha = .35f * alpha), Offset(0f, y), Offset(size.width, y), w, StrokeCap.Round)
                if (f > 0f) drawLine((if (f >= 1f && a >= 1f) accent else grey).copy(alpha = alpha), Offset(0f, y), Offset(size.width * f, y), w, StrokeCap.Round)
                if (a > 0f && a < 1f) drawLine(accent.copy(alpha = alpha), Offset(0f, y), Offset(size.width * a, y), w, StrokeCap.Round)
            }
        }
    })
}

/** Zeit + Lesestrich darunter (gleich breit wie die Zeit). */
@Composable
private fun TimeWithLine(ts: Long, status: Int?, readFrac: Float, prominent: Boolean, style: androidx.compose.ui.text.TextStyle) {
    Column(Modifier.width(IntrinsicSize.Max)) {
        Text(Fmt.clock(ts), style = style.copy(color = if (status == -1) C.danger else style.color))
        if (status != null) ReadLine(status, readFrac, prominent)
    }
}

/** Kopfzeile ÜBER dem Block (Discord-Stil): Gruppen mit Mini-Avatar + fester Namensfarbe, eigene mit Haken.
 *  Nur der neueste eigene Block hat große, animierte Haken; ältere kleiner und leiser. */
@Composable
private fun MessageHeader(r: MessageRow, isGroup: Boolean, isNew: Boolean, saved: Boolean, status: Int, prominent: Boolean, showTime: Boolean,
                          avatar: String?, readFrac: Float = 0f, onResend: () -> Unit) {
    val m = r.msg
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp, start = 2.dp, end = 4.dp),
        horizontalArrangement = if (m.fromMe) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.CenterVertically) {
        val who = if (isGroup && !m.fromMe) (r.senderName ?: m.senderJid?.let { Fmt.phone(it) })?.lowercase() else null
        if (who != null) {
            val col = memberColor(m.senderJid)
            Avatar(avatar, who, 24.dp, tint = col)
            Spacer(Modifier.width(8.dp))
            Text(who, style = T.body.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold), color = col, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            if (showTime) Spacer(Modifier.width(8.dp))
        }
        if (saved) { Icon(Ic.bookmark, "Read later", tint = LocalAccent.current, modifier = Modifier.size(12.dp)); Spacer(Modifier.width(4.dp)) }
        if (showTime && !m.fromMe) Text(Fmt.clock(m.ts), style = T.meta)
        if (m.fromMe && showTime) {
            TimeWithLine(m.ts, status, readFrac, prominent, T.meta.copy(color = if (prominent) C.fg2 else C.fg3))
            if (status == -1) {
                Spacer(Modifier.width(6.dp))
                Text("Resend", style = T.meta.copy(color = C.danger, fontWeight = FontWeight.SemiBold), modifier = Modifier.clip(CircleShape).tap { onResend() }.padding(horizontal = 4.dp, vertical = 2.dp))
            }
        }
    }
}

@Composable
private fun Bubble(r: MessageRow, player: VoicePlayer, link: ServiceLink, flash: Boolean, reacts: List<ReactionEntity>,
                   onDouble: () -> Unit, onLong: () -> Unit, onTap: () -> Unit = {}, timeInBubble: Boolean = false, detail: String? = null, readFrac: Float = 0f) {
    val m = r.msg
    val accent = LocalAccent.current
    val radius by Prefs.bubbleRadius.collectAsState()
    val shape = RoundedCornerShape(radius.dp)
    val glow by animateFloatAsState(if (flash) 1f else 0f, tween(if (flash) 200 else 900), label = "flash")
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        val maxW = maxWidth * 0.78f
        Column(Modifier.align(if (m.fromMe) Alignment.CenterEnd else Alignment.CenterStart).widthIn(max = maxW),
            horizontalAlignment = if (m.fromMe) Alignment.End else Alignment.Start) {
            val gestures = Modifier.pointerInput(m.id) { detectTapGestures(onTap = { onTap() }, onDoubleTap = { onDouble() }, onLongPress = { onLong() }) }
            if (m.kind == "sticker") StickerBubble(m, link, gestures)
            else Box(gestures.clip(shape).background(if (m.fromMe) C.bubbleMe(accent) else C.bubbleThem)
                .drawBehind { if (glow > 0f) drawRect(accent.copy(alpha = .35f * glow)) }) {
              Column(Modifier.width(IntrinsicSize.Max)) {
                m.quote?.let { QuoteBox(it, r.quoteName) }
                when (m.kind) {
                    "ptt", "audio" -> VoiceBubble(m, player, link)
                    "image", "video", "gif" -> PhotoBubble(m, link)
                    "text" -> Text(m.text ?: "", style = T.msg, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 9.dp, bottom = if (timeInBubble) 1.dp else 9.dp))
                    else -> Text(Fmt.preview(m.kind, m.text, m.seconds), style = T.msg, color = C.fg2, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 9.dp, bottom = if (timeInBubble) 1.dp else 9.dp))
                }
                if (timeInBubble) Row(Modifier.align(Alignment.End).padding(end = 12.dp, bottom = 6.dp, start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    TimeWithLine(m.ts, if (m.fromMe) (if (m.status == 1 && System.currentTimeMillis() / 1000 - m.ts > 90) -1 else m.status) else null,
                        readFrac, true, T.meta.copy(fontSize = 11.sp, color = C.fg2))
                }
              }
            }
            if (reacts.isNotEmpty()) ReactionPill(reacts, onLong)
            AnimatedVisibility(detail != null, enter = fadeIn(tween(160)) + expandVertically(tween(200, easing = EaseOut)), exit = fadeOut(tween(120)) + shrinkVertically(tween(160))) {
                var lastD by remember { mutableStateOf(detail) }
                if (detail != null) lastD = detail
                Text(lastD ?: "", style = T.meta.copy(fontSize = 11.5.sp, color = C.fg2, lineHeight = 16.sp), textAlign = if (m.fromMe) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Start,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
            }
        }
    }
}

@Composable
private fun QuoteBox(json: String, name: String?) {
    val accent = LocalAccent.current
    val q = remember(json) { runCatching { org.json.JSONObject(json) }.getOrNull() } ?: return
    val who = if (q.optBoolean("fromMe")) "you" else (name ?: q.optString("sender").takeIf { it.isNotEmpty() && it != "null" }?.let { Fmt.phone(it) } ?: "").lowercase()
    val txt = Fmt.preview(q.optString("kind", "text"), q.optString("text").takeIf { !q.isNull("text") }, 0)
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = .22f)).height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accent))
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            if (who.isNotEmpty()) Text(who, style = T.meta.copy(color = accent, fontWeight = FontWeight.SemiBold), maxLines = 1)
            Text(txt, style = T.body.copy(fontSize = 13.sp), color = C.fg2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Reaktionen unter der Blase: Glas-Pille, leicht überlappend, „pop“ beim Erscheinen. */
@Composable
private fun ReactionPill(reacts: List<ReactionEntity>, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val mine = reacts.any { it.sender == "me" }
    val sc = remember { Animatable(.6f) }
    LaunchedEffect(Unit) { sc.animateTo(1f, spring(dampingRatio = .5f, stiffness = 500f)) }
    val groups = reacts.groupBy { it.emoji }.entries.sortedByDescending { it.value.size }
    Row(Modifier.offset(y = (-6).dp).padding(horizontal = 8.dp).graphicsLayer { scaleX = sc.value; scaleY = sc.value }
        .clip(CircleShape).background(Color(0xFF1C1C22)).then(if (mine) Modifier.background(accent.copy(alpha = .18f)) else Modifier)
        .tap { onClick() }.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        groups.take(4).forEach { (e, _) -> Text(e, fontSize = 14.sp) }
        if (reacts.size > 1) { Spacer(Modifier.width(4.dp)); Text("${reacts.size}", style = T.meta.copy(color = C.fg2)) }
    }
}

/** Sticker (WebP, auch animiert) ohne Blase. Lädt beim ersten Anzeigen nach. */
@Composable
private fun StickerBubble(m: MessageEntity, link: ServiceLink, modifier: Modifier) {
    LaunchedEffect(m.id, m.mediaState) {
        if (m.mediaPath == null && m.mediaState == 0 && m.raw != null) link.send(Cmd.DOWNLOAD) { putString("id", m.id) }
    }
    val dr by produceState<android.graphics.drawable.Drawable?>(null, m.mediaPath) {
        value = m.mediaPath?.let { p -> withContext(Dispatchers.IO) { runCatching { android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(java.io.File(p))) }.getOrNull() } }
    }
    val d = dr
    if (d != null) {
        androidx.compose.ui.viewinterop.AndroidView({ android.widget.ImageView(it).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER } },
            modifier.size(150.dp), update = { iv ->
                if (iv.drawable !== d) { iv.setImageDrawable(d); (d as? android.graphics.drawable.AnimatedImageDrawable)?.apply { repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE; start() } }
            })
    } else Box(modifier.size(110.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = .05f)), contentAlignment = Alignment.Center) {
        if (m.mediaState == 1) CircularProgressIndicator(Modifier.size(22.dp), color = C.fg3, strokeWidth = 2.dp)
        else Text("Sticker", style = T.meta.copy(color = C.fg3))
    }
}

private val QUICK_EMOJI = listOf("❤️", "👍", "😂", "😮", "😢", "🙏")
private val MORE_EMOJI = listOf("🔥", "🥰", "😍", "😅", "🤣", "😭", "😡", "👏", "🎉", "💯", "🤔", "😎", "🙈", "💀", "👀", "✅", "❌", "🤝", "💪", "🥲", "😴", "🤯", "🫶", "😘")

/** Langdruck-Menü: Reaktionen + Antworten / Kopieren / Später lesen. Glas-Karte, Scale 0,92 → 1. */
@Composable
private fun MessageMenu(r: MessageRow?, reacts: Map<String, List<ReactionEntity>>, saved: Set<String>, onDismiss: () -> Unit,
                        onReact: (MessageEntity, String) -> Unit, onReply: (MessageRow) -> Unit, onSave: (MessageEntity, Boolean) -> Unit, onCopy: (String) -> Unit) {
    var last by remember { mutableStateOf(r) }
    if (r != null) last = r
    var more by remember(r?.msg?.id) { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(r != null) { onDismiss() }
    AnimatedVisibility(r != null, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
        val row = last ?: return@AnimatedVisibility
        val m = row.msg
        val mine = reacts[m.id]?.firstOrNull { it.sender == "me" }?.emoji
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)).pointerInput(Unit) { detectTapGestures { onDismiss() } }, contentAlignment = Alignment.Center) {
            Column(Modifier.padding(24.dp).animateEnterExit(enter = scaleIn(tween(200, easing = EaseOut), initialScale = .92f), exit = scaleOut(tween(140), targetScale = .95f)),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Glass(Modifier.wrapContentWidth(), RoundedCornerShape(28.dp), minAlpha = .8f) {
                    Column(Modifier.padding(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            QUICK_EMOJI.forEach { e -> EmojiBtn(e, e == mine) { onReact(m, if (e == mine) "" else e); onDismiss() } }
                            Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = .08f)).tap { more = !more }, contentAlignment = Alignment.Center) {
                                Icon(Ic.plus, "More", tint = C.fg, modifier = Modifier.size(18.dp))
                            }
                        }
                        AnimatedVisibility(more) {
                            Column { MORE_EMOJI.chunked(7).forEach { line -> Row { line.forEach { e -> EmojiBtn(e, e == mine) { onReact(m, e); onDismiss() } } } } }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Glass(Modifier.width(240.dp), RoundedCornerShape(22.dp), minAlpha = .8f) {
                    Column(Modifier.padding(6.dp)) {
                        MenuRow(Ic.reply, "Reply") { onReply(row); onDismiss() }
                        if (!m.text.isNullOrBlank()) MenuRow(Ic.copy, "Copy") { onCopy(m.text); onDismiss() }
                        val isSaved = m.id in saved
                        MenuRow(Ic.bookmark, if (isSaved) "Remove from “Read later”" else "Read later") { onSave(m, !isSaved); onDismiss() }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmojiBtn(e: String, selected: Boolean, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Box(Modifier.size(40.dp).clip(CircleShape).background(if (selected) accent.copy(alpha = .25f) else Color.Transparent).tap(scaleTo = .85f, onClick = onClick),
        contentAlignment = Alignment.Center) { Text(e, fontSize = 22.sp) }
}

@Composable
fun MenuRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color = LocalAccent.current, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).tap(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)); Text(label, style = T.body)
    }
}

@Composable
private fun VoiceBubble(m: MessageEntity, player: VoicePlayer, link: ServiceLink) {
    val ctx = LocalContext.current
    val playing = player.playingId == m.id
    val levels = remember(m.id, m.wave) { waveLevels(m.wave, m.id) }
    val progress = if (playing && m.seconds > 0) (player.posMs / 1000f / m.seconds).coerceIn(0f, 1f) else 0f
    Row(Modifier.width(250.dp).padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White).tap {
            when {
                m.mediaPath != null -> { if (!player.toggle(m.id, m.mediaPath)) Toast.makeText(ctx, "Playback failed", Toast.LENGTH_SHORT).show() }
                m.mediaState != 1 -> link.send(Cmd.DOWNLOAD) { putString("id", m.id) }
            }
        }, contentAlignment = Alignment.Center) {
            if (m.mediaPath == null && m.mediaState == 1) CircularProgressIndicator(Modifier.size(18.dp), color = C.onAccent, strokeWidth = 2.dp)
            else IconSwap(playing && !player.paused, Ic.pause, Ic.play, C.onAccent, 16.dp, playOffset = true)
        }
        Spacer(Modifier.width(10.dp))
        Waveform(levels, progress, Modifier.weight(1f).height(26.dp))
        Spacer(Modifier.width(10.dp))
        val rest = if (playing) (m.seconds - player.posMs / 1000).coerceAtLeast(0) else m.seconds
        Text(if (m.mediaPath == null && m.mediaState == 3) "–" else Fmt.dur(rest), style = T.meta.copy(color = C.fg2))
        AnimatedVisibility(playing, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
            val sp = player.speed
            Box(Modifier.padding(start = 8.dp).clip(CircleShape).background(Color.White.copy(alpha = .12f)).tap(scaleTo = .9f) {
                val n = when (sp) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
                player.changeSpeed(n); Prefs.setVoiceSpeed(n)
            }.padding(horizontal = 8.dp, vertical = 3.dp)) {
                Text(when (sp) { 1.5f -> "1.5×"; 2f -> "2×"; else -> "1×" }, style = T.meta.copy(color = C.fg, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum", fontFamily = Inter))
            }
        }
    }
}

/** Mikro ↔ Senden, Play ↔ Pause: Crossfade + Scale 0,6, 180 ms. */
@Composable
fun IconSwap(alt: Boolean, altIcon: androidx.compose.ui.graphics.vector.ImageVector, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, size: androidx.compose.ui.unit.Dp, playOffset: Boolean = false) {
    AnimatedContent(alt, transitionSpec = {
        (fadeIn(tween(180)) + scaleIn(tween(180), initialScale = .6f)) togetherWith (fadeOut(tween(180)) + scaleOut(tween(180), targetScale = .6f))
    }, label = "swap") { a ->
        Icon(if (a) altIcon else icon, null, tint = tint, modifier = Modifier.size(size).offset(x = if (!a && playOffset) 1.dp else 0.dp))
    }
}

@Composable
private fun PhotoBubble(m: MessageEntity, link: ServiceLink) {
    val img by produceState<ImageBitmap?>(null, m.mediaPath, m.thumb) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                m.mediaPath?.let { BitmapFactory.decodeFile(it)?.asImageBitmap() }
                    ?: m.thumb?.let { val b = android.util.Base64.decode(it, android.util.Base64.DEFAULT); BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }
            }.getOrNull()
        }
    }
    Column(Modifier.width(260.dp).padding(4.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .06f))
            .tap(scaleTo = .99f) { if (m.kind == "image" && m.mediaPath == null && m.mediaState != 1) link.send(Cmd.DOWNLOAD) { putString("id", m.id) } },
            contentAlignment = Alignment.Center) {
            img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (m.kind != "image") Box(Modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = .45f)), contentAlignment = Alignment.Center) {
                Icon(Ic.play, null, tint = Color.White, modifier = Modifier.size(18.dp).offset(x = 1.dp))
            } else if (m.mediaPath == null && m.mediaState == 1) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
        }
        if (!m.text.isNullOrBlank()) Text(m.text, style = T.msg, modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 5.dp))
    }
}

// ======================= Emoji / Sticker =======================
private val EMOJIS = ("😀 😃 😄 😁 😆 😅 🤣 😂 🙂 😉 😊 😇 🥰 😍 🤩 😘 😗 😚 😋 😛 😜 🤪 😝 🤗 🤭 🤫 🤔 🤐 🤨 😐 😑 😶 😏 😒 🙄 😬 😌 😔 😪 😴 😷 🤒 🥵 🥶 🥴 😵 🤯 🤠 🥳 😎 🤓 🧐 😕 😟 🙁 😮 😯 😲 😳 🥺 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 💀 💩 🤡 👻 👽 🤖 " +
    "👍 👎 👌 🤌 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ ✋ 👋 👏 🙌 🫶 👐 🤲 🤝 🙏 💪 👀 🧠 " +
    "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 💯 💢 💥 💫 💦 💨 🔥 ✨ ⭐ 🌟 ⚡ 🎉 🎊 🎁 🎂 🍕 🍔 🍟 🍺 🍻 🥂 ☕ ⚽ 🏀 🎮 🎧 🎵 📷 📱 💻 ⏰ 📌 ✅ ❌ ❓ ❗ ➡️ 🆗 🇩🇪").split(' ')

@Composable
private fun EmojiStickerPanel(dao: WaDao, onEmoji: (String) -> Unit, onSticker: (String) -> Unit) {
    val accent = LocalAccent.current
    var tab by remember { mutableIntStateOf(0) }
    val stickers by produceState<List<String>>(emptyList()) { value = withContext(Dispatchers.IO) { dao.recentStickers().filter { java.io.File(it).exists() } } }
    Glass(Modifier.fillMaxWidth().height(300.dp).padding(bottom = 6.dp), RoundedCornerShape(24.dp), minAlpha = .75f) {
        Column(Modifier.fillMaxSize().padding(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(4.dp)) {
                Chip("Emoji", tab == 0) { tab = 0 }
                Chip("Sticker", tab == 1) { tab = 1 }
            }
            if (tab == 0) androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Adaptive(42.dp), Modifier.fillMaxSize()) {
                items(EMOJIS.size) { i ->
                    Box(Modifier.size(42.dp).clip(CircleShape).tap(scaleTo = .85f) { onEmoji(EMOJIS[i]) }, contentAlignment = Alignment.Center) { Text(EMOJIS[i], fontSize = 24.sp) }
                }
            } else if (stickers.isEmpty()) Text("No stickers yet. Received stickers show up here.", style = T.body.copy(fontSize = 14.sp), color = C.fg3, modifier = Modifier.padding(12.dp))
            else androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Adaptive(76.dp), Modifier.fillMaxSize()) {
                items(stickers.size) { i ->
                    val p = stickers[i]
                    val img by produceState<ImageBitmap?>(null, p) {
                        value = withContext(Dispatchers.IO) { runCatching { android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(java.io.File(p))) { d, _, _ -> d.setTargetSize(160, 160) }.asImageBitmap() }.getOrNull() }
                    }
                    Box(Modifier.size(76.dp).padding(4.dp).clip(RoundedCornerShape(14.dp)).tap(scaleTo = .9f) { onSticker(p) }, contentAlignment = Alignment.Center) {
                        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                    }
                }
            }
        }
    }
}

// ======================= Eingabeleiste =======================
@Composable
private fun InputBar(jid: String, link: ServiceLink, ctx: Context, modifier: Modifier, replyTo: MessageRow?, isGroup: Boolean, me: String?, dao: WaDao, onClearReply: () -> Unit) {
    var emojiOpen by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(emojiOpen) { emojiOpen = false }
    val quick by Prefs.quickReplies.collectAsState()
    val accent = LocalAccent.current
    var text by remember(jid) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val recorder = remember { VoiceRecorder(ctx) }
    var recording by remember { mutableStateOf(false) }
    var recStart by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(0L) }
    var popOpen by remember { mutableStateOf(false) }
    LaunchedEffect(recording) { while (recording) { now = System.currentTimeMillis(); delay(200) } }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) Toast.makeText(ctx, "Voice messages need microphone permission", Toast.LENGTH_LONG).show()
    }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    val hasText = text.isNotBlank()

    Box(modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
        // Plus-Popover: 200 ms easeOut ab Scale 0,95, Ursprung = Plus-Knopf; zu 160 ms easeIn
        AnimatedVisibility(popOpen, Modifier.align(Alignment.BottomStart).padding(bottom = 64.dp),
            enter = fadeIn(tween(200, easing = EaseOut)) + scaleIn(tween(200, easing = EaseOut), initialScale = .95f, transformOrigin = TransformOrigin(0f, 1f)),
            exit = fadeOut(tween(160, easing = EaseIn)) + scaleOut(tween(160, easing = EaseIn), targetScale = .95f, transformOrigin = TransformOrigin(0f, 1f))) {
            Glass(Modifier.width(220.dp), RoundedCornerShape(22.dp), minAlpha = .70f) {
                Column(Modifier.padding(6.dp)) {
                    listOf(Ic.image to "Photo & video", Ic.camera to "Camera", Ic.file to "Document", Ic.pin to "Location").forEach { (ic, l) ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).tap { popOpen = false; soon(ctx, l) }.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(ic, null, tint = accent, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)); Text(l, style = T.body)
                        }
                    }
                    if (quick.isNotEmpty()) {
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .08f)))
                        Text("Quick replies", style = T.meta.copy(color = C.fg3), modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 2.dp))
                        quick.forEach { q ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).tap { popOpen = false; text = q }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Ic.bolt, null, tint = accent, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(12.dp))
                                Text(q, style = T.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter)) {
        AnimatedVisibility(emojiOpen, enter = fadeIn(tween(180)) + expandVertically(tween(220, easing = EaseOut), expandFrom = Alignment.Bottom),
            exit = fadeOut(tween(140)) + shrinkVertically(tween(180), shrinkTowards = Alignment.Bottom)) {
            EmojiStickerPanel(dao, onEmoji = { text += it }, onSticker = { p -> emojiOpen = false; link.send(Cmd.SEND_STICKER) { putString("jid", jid); putString("path", p) } })
        }
        AnimatedVisibility(replyTo != null, enter = fadeIn(tween(180)) + expandVertically(tween(200, easing = EaseOut)), exit = fadeOut(tween(140)) + shrinkVertically(tween(160))) {
            var lastReply by remember { mutableStateOf(replyTo) }
            if (replyTo != null) lastReply = replyTo
            val q = lastReply ?: return@AnimatedVisibility
            Glass(Modifier.fillMaxWidth().padding(bottom = 6.dp), RoundedCornerShape(20.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(3.dp).height(32.dp).clip(CircleShape).background(accent)); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (q.msg.fromMe) "you" else (q.senderName ?: q.msg.senderJid?.let { Fmt.phone(it) } ?: "").lowercase(), style = T.meta.copy(color = accent, fontWeight = FontWeight.SemiBold))
                        Text(Fmt.preview(q.msg.kind, q.msg.text, q.msg.seconds), style = T.body.copy(fontSize = 13.5.sp), color = C.fg2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.size(32.dp).clip(CircleShape).tap { onClearReply() }, contentAlignment = Alignment.Center) { Icon(Ic.close, "Cancel", tint = C.fg2, modifier = Modifier.size(16.dp)) }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glass(Modifier.weight(1f).heightIn(min = 54.dp), RoundedCornerShape(27.dp)) {
                Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val rot by animateFloatAsState(if (popOpen) 45f else 0f, tween(200, easing = EaseOut), label = "rot")
                    Box(Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = .08f)).tap { popOpen = !popOpen }, contentAlignment = Alignment.Center) {
                        Icon(Ic.plus, "Attach", tint = C.fg, modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = rot })
                    }
                    Spacer(Modifier.width(10.dp))
                    if (recording) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(C.danger)); Spacer(Modifier.width(8.dp))
                        Text("Recording ${Fmt.dur(((now - recStart) / 1000).toInt().coerceAtLeast(0))} · release to send", style = T.body.copy(fontSize = 14.sp, fontFeatureSettings = "tnum", fontFamily = Inter), color = C.fg2)
                    } else Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        if (text.isEmpty()) Text("Message", style = T.body.copy(fontSize = 15.5.sp), color = C.fg3)
                        BasicTextField(text, { text = it }, textStyle = T.body.copy(fontSize = 15.5.sp), maxLines = 5,
                            cursorBrush = SolidColor(accent), modifier = Modifier.fillMaxWidth())
                    }
                    if (!recording) Box(Modifier.size(38.dp).clip(CircleShape).tap { emojiOpen = !emojiOpen; popOpen = false }, contentAlignment = Alignment.Center) {
                        Icon(Ic.smile, "Emoji and stickers", tint = if (emojiOpen) accent else C.fg2, modifier = Modifier.size(21.dp))
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            val btnScale by animateFloatAsState(if (recording) 1.15f else 1f, tween(200, easing = EaseOut), label = "rec")
            Box(Modifier.size(54.dp).graphicsLayer { scaleX = btnScale; scaleY = btnScale }.clip(CircleShape).background(if (recording) C.danger else accent)
                .then(if (hasText) Modifier.tap {
                    val t = text.trim(); text = ""
                    val q = replyTo?.msg
                    link.send(Cmd.SEND_TEXT) { putString("jid", jid); putString("text", t); if (q != null) putString("quoted", q.id) }
                    onClearReply()
                } else Modifier.pointerInput(jid) {
                    detectTapGestures(onPress = {
                        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            permLauncher.launch(Manifest.permission.RECORD_AUDIO); return@detectTapGestures
                        }
                        if (!recorder.start(scope)) { Toast.makeText(ctx, "Recording failed", Toast.LENGTH_SHORT).show(); return@detectTapGestures }
                        recording = true; recStart = System.currentTimeMillis(); now = recStart
                        val released = tryAwaitRelease()
                        recording = false
                        val res = if (released) recorder.stop() else { recorder.cancel(); null }
                        if (res == null) { if (released) Toast.makeText(ctx, "Hold to record", Toast.LENGTH_SHORT).show(); return@detectTapGestures }
                        link.send(Cmd.SEND_VOICE) {
                            putString("jid", jid); putString("path", res.file.absolutePath)
                            putInt("seconds", res.seconds); putIntArray("waveform", res.waveform)
                        }
                    })
                }), contentAlignment = Alignment.Center) {
                IconSwap(hasText, Ic.send, Ic.mic, C.onAccent, 22.dp)
            }
        }
        }
    }
}
