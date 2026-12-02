package dev.waremake.app.ui

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.waremake.app.Fmt
import dev.waremake.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.math.abs

// ======================= Navigation (aus allen Bildschirmen erreichbar) =======================
interface Nav {
    fun chat(jid: String, focus0: String? = null)
    fun info()
    fun page(name: String)
    fun back()
}
val LocalNav = staticCompositionLocalOf<Nav> { error("Nav missing") }

/** UI-seitige DB-Änderung (lokale Funktionen): schreiben und alle Bildschirme neu laden. */
suspend fun uiWrite(block: suspend () -> Unit) { withContext(Dispatchers.IO) { block() }; DbVersion.v.value++ }

@Composable
private fun PageHead(title: String, onBack: () -> Unit, right: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassIconButton(Ic.back, desc = "Back", onClick = onBack)
        Spacer(Modifier.width(14.dp))
        Text(title, style = T.h1.copy(fontSize = 26.sp), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        right()
    }
}

// ======================= Filter-Chips + Ordner =======================
sealed class ChatFilter(val key: String, val label: String) {
    object All : ChatFilter("all", "All")
    object Unread : ChatFilter("unread", "Unread")
    object Unanswered : ChatFilter("unanswered", "Unanswered")
    object Media : ChatFilter("media", "Media")
    object Unknown : ChatFilter("unknown", "Unknown")
    class Folder(val id: Long, name: String) : ChatFilter("f$id", name)
}

@Composable
fun FilterChips(filters: List<ChatFilter>, sel: String, onSel: (ChatFilter) -> Unit, onLongFolder: (ChatFilter.Folder) -> Unit, onAddFolder: () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        filters.forEach { f ->
            Chip(f.label, f.key == sel, icon = if (f is ChatFilter.Folder) Ic.folder else null,
                onLong = if (f is ChatFilter.Folder) ({ onLongFolder(f) }) else null) { onSel(f) }
        }
        Chip("Folder", false, icon = Ic.plus) { onAddFolder() }
    }
}

@Composable
fun Chip(label: String, on: Boolean, icon: ImageVector? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val bg by animateColorAsState(if (on) accent.copy(alpha = .20f) else Color.White.copy(alpha = .05f), tween(200), label = "chip")
    val fg by animateColorAsState(if (on) accent else C.fg2, tween(200), label = "chipfg")
    val bd by animateColorAsState(if (on) accent.copy(alpha = .45f) else C.line2, tween(200), label = "chipbd")
    Row(Modifier.height(34.dp).clip(CircleShape).background(bg).border(1.dp, bd, CircleShape)
        .pointerInput(onLong) { detectTapGestures(onTap = { onClick() }, onLongPress = { onLong?.invoke() }) }
        .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = fg, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(6.dp)) }
        Text(label, style = T.body.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium), color = fg)
    }
}

/** Filtert die Chatliste. mediaJids = Chats mit Medien, folderJids = Zuordnung Ordner → Chats. */
fun applyFilter(list: List<ChatRow>, f: String, mediaJids: Set<String>, folderJids: Map<Long, Set<String>>): List<ChatRow> = when {
    f == "unread" -> list.filter { it.chat.unread > 0 }
    f == "unanswered" -> list.filter { !it.chat.lastFromMe && it.chat.lastTs > 0 }
    f == "media" -> list.filter { it.chat.jid in mediaJids }
    f == "unknown" -> list.filter { it.contactName == null && it.chat.name.isNullOrBlank() }
    f.startsWith("f") -> { val s = folderJids[f.drop(1).toLongOrNull()] ?: emptySet(); list.filter { it.chat.jid in s } }
    else -> list
}

// ======================= Dialoge =======================
@Composable
fun GlassDialog(visible: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(visible) { onDismiss() }
    AnimatedVisibility(visible, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)).pointerInput(Unit) { detectTapGestures { onDismiss() } }.imePadding(),
            contentAlignment = Alignment.Center) {
            Glass(Modifier.padding(28.dp).fillMaxWidth().animateEnterExit(enter = scaleIn(tween(200, easing = EaseOut), initialScale = .92f))
                .pointerInput(Unit) { detectTapGestures { } }, RoundedCornerShape(26.dp), minAlpha = .85f) {
                Column(Modifier.padding(8.dp), content = content)
            }
        }
    }
}

@Composable
fun TextFieldGlass(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, autoFocus: Boolean = false, onDone: () -> Unit = {}) {
    val accent = LocalAccent.current
    val fr = remember { FocusRequester() }
    LaunchedEffect(autoFocus) { if (autoFocus) runCatching { fr.requestFocus() } }
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = .06f)).border(1.dp, C.line2, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
        if (value.isEmpty()) Text(hint, style = T.body.copy(fontSize = 15.5.sp), color = C.fg3)
        BasicTextField(value, onChange, textStyle = T.body.copy(fontSize = 15.5.sp), singleLine = true, cursorBrush = SolidColor(accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.fillMaxWidth().focusRequester(fr))
    }
}

/** Langdruck auf einen Chat: anheften, archivieren, Ordner zuordnen. */
@Composable
fun ChatActions(row: ChatRow?, me: String?, dao: WaDao, onDismiss: () -> Unit, onNewFolder: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var last by remember { mutableStateOf(row) }
    if (row != null) last = row
    val folders by dbQuery<List<FolderEntity>>(emptyList(), row?.chat?.jid) { dao.folders() }
    val inFolders by dbQuery<Set<Long>>(emptySet(), row?.chat?.jid) { val j = row?.chat?.jid; dao.folderChats().filter { it.jid == j }.map { it.folderId }.toSet() }
    GlassDialog(row != null, onDismiss) {
        val r = last ?: return@GlassDialog
        val c = r.chat
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(c.avatarPath, displayName(r, c.jid, me), 40.dp); Spacer(Modifier.width(12.dp))
            Text(displayName(r, c.jid, me), style = T.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MenuRow(Ic.tack, if (c.pinned > 0) "Unpin" else "Pin") { scope.launch { uiWrite { dao.setPinned(c.jid, if (c.pinned > 0) 0 else System.currentTimeMillis() / 1000) } }; onDismiss() }
        MenuRow(Ic.archive, if (c.archived) "Unarchive" else "Archive") { scope.launch { uiWrite { dao.setArchived(c.jid, !c.archived) } }; onDismiss() }
        if (folders.isNotEmpty()) {
            Text("Folders", style = T.meta.copy(color = C.fg3), modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp))
            folders.forEach { f ->
                val on = f.id in inFolders
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).tap {
                    scope.launch { uiWrite { if (on) dao.delFolderChat(f.id, c.jid) else dao.putFolderChat(FolderChatEntity(f.id, c.jid)) } }
                }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.folder, null, tint = LocalAccent.current, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(12.dp))
                    Text(f.name, style = T.body, modifier = Modifier.weight(1f))
                    Toggle(on) { v -> scope.launch { uiWrite { if (!v) dao.delFolderChat(f.id, c.jid) else dao.putFolderChat(FolderChatEntity(f.id, c.jid)) } } }
                }
            }
        }
        MenuRow(Ic.plus, "New folder with this chat") { onNewFolder(c.jid) }
    }
}

@Composable
fun FolderNameDialog(visible: Boolean, onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember(visible) { mutableStateOf("") }
    GlassDialog(visible, onDismiss) {
        Text("New folder", style = T.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp), modifier = Modifier.padding(10.dp))
        TextFieldGlass(name, { name = it.take(24) }, "Name, e.g. Work", Modifier.fillMaxWidth().padding(horizontal = 4.dp), autoFocus = true) {
            if (name.isNotBlank()) onCreate(name.trim())
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) {
            DialogBtn("Cancel", false, onDismiss)
            DialogBtn("Create", true) { if (name.isNotBlank()) onCreate(name.trim()) }
        }
    }
}

@Composable
fun DialogBtn(label: String, primary: Boolean, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Box(Modifier.padding(4.dp).clip(CircleShape).background(if (primary) accent else Color.Transparent).tap(onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp)) {
        Text(label, style = T.body.copy(fontWeight = FontWeight.SemiBold), color = if (primary) C.onAccent else C.fg2)
    }
}

@Composable
fun FolderMenu(f: ChatFilter.Folder?, dao: WaDao, onDismiss: () -> Unit, onDeleted: () -> Unit) {
    val scope = rememberCoroutineScope()
    var last by remember { mutableStateOf(f) }
    if (f != null) last = f
    GlassDialog(f != null, onDismiss) {
        val x = last ?: return@GlassDialog
        Text("Folder “${x.label}”", style = T.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp), modifier = Modifier.padding(10.dp))
        Text("Add chats by long-pressing them in the list.", style = T.body.copy(fontSize = 13.5.sp), color = C.fg3, modifier = Modifier.padding(horizontal = 10.dp))
        Spacer(Modifier.height(6.dp))
        MenuRow(Ic.close, "Delete folder", tint = C.danger) { scope.launch { uiWrite { dao.clearFolder(x.id); dao.delFolder(x.id) } }; onDeleted(); onDismiss() }
    }
}

// ======================= Wischgesten in der Liste =======================
/** Nach rechts = anheften/loslösen, nach links = archivieren. Farbiger Hintergrund mit Symbol, Feder zurück. */
@Composable
fun SwipeRow(pinned: Boolean, archived: Boolean, onPin: () -> Unit, onArchive: () -> Unit, content: @Composable () -> Unit) {
    val off = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val thr = with(LocalDensity.current) { 84.dp.toPx() }
    val view = LocalView.current
    var armed by remember { mutableStateOf(false) }
    val accent = LocalAccent.current
    Box(Modifier.pointerInput(pinned, archived) {
        detectHorizontalDragGestures(
            onDragStart = { armed = false },
            onDragEnd = {
                val v = off.value
                if (v >= thr) onPin() else if (v <= -thr) onArchive()
                scope.launch { off.animateTo(0f, spring(dampingRatio = .75f, stiffness = 420f)) }
            },
            onDragCancel = { scope.launch { off.animateTo(0f, spring()) } },
        ) { ch, dx ->
            ch.consume()
            val nv = (off.value + dx * .7f).coerceIn(-thr * 1.4f, thr * 1.4f)
            scope.launch { off.snapTo(nv) }
            val now = abs(nv) >= thr
            if (now != armed) { armed = now; if (now) view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM) }
        }
    }) {
        val v = off.value
        if (v != 0f) {
            val p = (abs(v) / thr).coerceIn(0f, 1f)
            val right = v > 0
            Box(Modifier.matchParentSize().padding(horizontal = 8.dp, vertical = 2.dp).clip(RoundedCornerShape(22.dp))
                .background((if (right) accent else C.amber).copy(alpha = .10f + .18f * p))) {
                Row(Modifier.align(if (right) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 22.dp).graphicsLayer { alpha = p; scaleX = .7f + .3f * p; scaleY = scaleX },
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (right) Ic.tack else Ic.archive, null, tint = if (right) accent else C.amber, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (right) (if (pinned) "Unpin" else "Pin") else (if (archived) "Unarchive" else "Archive"),
                        style = T.meta.copy(fontWeight = FontWeight.SemiBold), color = if (right) accent else C.amber)
                }
            }
        }
        Box(Modifier.graphicsLayer { translationX = v }) { content() }
    }
}

// ======================= Chat-Info (Aufbau wie WhatsApp: großer Kopf → schrumpft, Tabs kleben oben) =======================
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ChatInfoScreen(jid: String, kv: Map<String, String?>, dao: WaDao, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val accent = LocalAccent.current
    val me = kv["me"]
    val chat by dbQuery<ChatRow?>(null, jid) { dao.chatOnce(jid) }
    val media by dbQuery<List<MessageEntity>>(emptyList(), jid) { dao.mediaOf(jid) }
    val isGroup = jid.endsWith("@g.us")
    val meta = remember(kv["gmeta:$jid"]) { kv["gmeta:$jid"]?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } }
    val admins = remember(meta) { meta?.optJSONArray("admins")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet() }
    val desc = meta?.optString("desc")?.takeIf { it.isNotBlank() && it != "null" }
    val members by produceState<List<Pair<String, ChatRow?>>>(emptyList(), jid, chat?.chat?.members) {
        val a = chat?.chat?.members?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return@produceState
        value = withContext(Dispatchers.IO) { (0 until a.length()).map { a.getString(it) }.map { j -> j to dao.chatOnce(j) } }
    }
    val contacts by produceState<Map<String, String>>(emptyMap(), jid) {
        if (isGroup) value = withContext(Dispatchers.IO) { dao.allContacts().associate { it.jid to (it.name ?: it.notify ?: it.verified ?: Fmt.phone(it.jid)).lowercase() } }
    }
    val stats by dbQuery<Stats?>(null, jid) { dao.chatStats(jid) }
    val hours by dbQuery<List<KeyCount>>(emptyList(), jid) { dao.chatHours(jid) }
    val topSenders by dbQuery<List<Triple<String, String?, Int>>>(emptyList(), jid) {
        if (!isGroup) emptyList() else dao.topSenders(jid).map { t ->
            val r = dao.chatOnce(t.j)
            Triple(r?.let { displayName(it, t.j, me) } ?: dao.contact(t.j)?.let { (it.name ?: it.notify)?.lowercase() } ?: Fmt.phone(t.j), r?.chat?.avatarPath, t.n)
        }
    }
    val title = displayName(chat, jid, me)
    val muted = kv["mute:$jid"] == "1"
    val c = chat?.chat
    val tabs = if (isGroup) listOf("Members", "Media", "Statistics", "Settings") else listOf("Media", "Statistics", "Settings")
    var tab by rememberSaveable(jid) { mutableStateOf(tabs.first()) }
    var allMembers by remember { mutableStateOf(false) }
    var descOpen by remember { mutableStateOf(false) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val collapsed by remember { derivedStateOf { list.firstVisibleItemIndex >= 1 } }
    val sortedMembers = remember(members, admins) { members.sortedWith(compareBy({ it.first != me }, { it.first !in admins })) }

    Box(Modifier.fillMaxSize().background(C.bg).shimmerBg(accent)) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 60.dp)) {
            item("head") {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(c?.avatarPath, title, 132.dp, Modifier.sharedAvatar(jid))
                    Spacer(Modifier.height(14.dp))
                    Text(title, style = T.h1.copy(fontSize = 26.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(if (isGroup) "Group · ${members.size} members" else Fmt.phone(jid), style = T.body.copy(fontSize = 15.sp, fontFeatureSettings = "tnum", fontFamily = Inter), color = C.fg2)
                    if (desc != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(desc, style = T.body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = C.fg2, maxLines = if (descOpen) 40 else 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 28.dp).animateContentSize())
                        if (!descOpen && desc.length > 80) Text("Read more", style = T.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = accent,
                            modifier = Modifier.padding(top = 4.dp).clip(CircleShape).tap { descOpen = true }.padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        InfoAction(Ic.search, "Search", false, Modifier.weight(1f)) { nav.page("search") }
                        InfoAction(if (muted) Ic.bellOff else Ic.bell, if (muted) "Muted" else "Sound on", muted, Modifier.weight(1f)) {
                            scope.launch { uiWrite { dao.putKv(KvEntity("mute:$jid", if (muted) null else "1")) } }
                            Toast.makeText(ctx, if (muted) "Notifications on" else "Muted", Toast.LENGTH_SHORT).show()
                        }
                        val pinned = (c?.pinned ?: 0) > 0
                        InfoAction(Ic.tack, if (pinned) "Pinned" else "Pin", pinned, Modifier.weight(1f)) {
                            scope.launch { uiWrite { dao.setPinned(jid, if (pinned) 0 else System.currentTimeMillis() / 1000) } }
                        }
                    }
                }
            }
            stickyHeader("tabs") {
                Column(Modifier.fillMaxWidth().background(if (collapsed) C.bg else Color.Transparent)) {
                    // geschrumpfter Kopf: Zurück + Mini-Avatar + Name
                    AnimatedVisibility(collapsed, enter = fadeIn(tween(180)) + expandVertically(tween(220, easing = EaseOut)), exit = fadeOut(tween(140)) + shrinkVertically(tween(180))) {
                        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 12.dp, end = 16.dp, top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            GlassIconButton(Ic.back, size = 40.dp, desc = "Back", onClick = onBack)
                            Spacer(Modifier.width(10.dp))
                            Avatar(c?.avatarPath, title, 32.dp); Spacer(Modifier.width(10.dp))
                            Text(title, style = T.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        tabs.forEach { t -> Chip(t, t == tab) { tab = t } }
                    }
                }
            }
            when (tab) {
                "Members" -> {
                    item { SectionLabel("${members.size} members") }
                    val shown = if (allMembers) sortedMembers else sortedMembers.take(10)
                    items(shown, key = { "m" + it.first }) { (j, r) ->
                        val n = if (j == me) "you" else r?.let { displayName(it, j, me) } ?: contacts[j] ?: Fmt.phone(j)
                        Row(Modifier.fillMaxWidth().animateItem().padding(horizontal = 8.dp).clip(RoundedCornerShape(20.dp)).tap(enabled = j != me) { onOpen(j) }
                            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(r?.chat?.avatarPath, n, 44.dp, tint = memberColor(j)); Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(n, style = T.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (j != me && j.endsWith("@s.whatsapp.net")) Text(Fmt.phone(j), style = T.body.copy(fontSize = 12.5.sp, fontFamily = Inter, fontFeatureSettings = "tnum"), color = C.fg3)
                            }
                            if (j in admins) Text("Admin", style = T.meta.copy(fontSize = 11.sp, color = accent, fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.clip(CircleShape).background(accent.copy(alpha = .14f)).padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                    if (!allMembers && sortedMembers.size > 10) item {
                        Text("View all ${sortedMembers.size}", style = T.body.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = accent,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp).clip(CircleShape).tap { allMembers = true }.padding(horizontal = 6.dp, vertical = 4.dp))
                    }
                }
                "Media" -> {
                    item { SectionLabel("Media · ${stats?.media ?: 0}") }
                    if (media.isEmpty()) item { Text("No downloaded media yet", style = T.body, color = C.fg3, modifier = Modifier.padding(24.dp)) }
                    items(media.chunked(3), key = { "r" + it.first().id }) { row ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { m -> Box(Modifier.weight(1f).aspectRatio(1f)) { MediaThumb(m, Modifier.fillMaxSize()) } }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                "Statistics" -> chatStatsSection(stats, hours, topSenders)
                else -> {
                    item { SectionLabel("Settings") }
                    item {
                        Column(Modifier.padding(horizontal = 8.dp)) {
                            SRow(if (muted) Ic.bellOff else Ic.bell, "Notifications", if (muted) "Muted" else "On") {
                                Toggle(!muted) { on -> scope.launch { uiWrite { dao.putKv(KvEntity("mute:$jid", if (on) null else "1")) } } }
                            }
                            SRow(Ic.archive, "Archived", "Only in this app") { Toggle(c?.archived == true) { v -> scope.launch { uiWrite { dao.setArchived(jid, v) } } } }
                            SRow(Ic.tack, "Pinned", "Only in this app") { Toggle((c?.pinned ?: 0) > 0) { v -> scope.launch { uiWrite { dao.setPinned(jid, if (v) System.currentTimeMillis() / 1000 else 0) } } } }
                            meta?.optLong("created")?.takeIf { it > 0 }?.let { t ->
                                SRow(Ic.groups, "Created", java.text.SimpleDateFormat("MMMM d, yyyy", java.util.Locale.US).format(java.util.Date(t * 1000))) {}
                            }
                        }
                    }
                }
            }
            item("pad") { Spacer(Modifier.height(480.dp)) }   // damit der Kopf auch bei kurzen Tabs schrumpfen kann
        }
        // großer Zustand: nur Zurück-Knopf oben links
        AnimatedVisibility(!collapsed, Modifier.statusBarsPadding().padding(start = 12.dp, top = 12.dp), enter = fadeIn(tween(160)), exit = fadeOut(tween(120))) {
            GlassIconButton(Ic.back, desc = "Back", onClick = onBack)
        }
    }
}

@Composable
private fun InfoAction(icon: ImageVector, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val bg by animateColorAsState(if (on) accent.copy(alpha = .18f) else Color.White.copy(alpha = .05f), tween(200), label = "ia")
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(bg).border(1.dp, C.line2, RoundedCornerShape(20.dp)).tap(onClick = onClick).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = if (on) accent else C.fg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, style = T.meta.copy(fontSize = 12.5.sp), color = if (on) accent else C.fg2)
    }
}

@Composable
private fun MediaThumb(m: MessageEntity, modifier: Modifier = Modifier.size(96.dp)) {
    val img by produceState<ImageBitmap?>(null, m.mediaPath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val o = BitmapFactory.Options().apply { inSampleSize = 4 }
                m.mediaPath?.let { BitmapFactory.decodeFile(it, o)?.asImageBitmap() }
            }.getOrNull()
        }
    }
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .06f))) {
        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = if (m.kind == "sticker") ContentScale.Fit else ContentScale.Crop) }
    }
}

// ======================= Suche (FTS4) =======================
@Composable
fun SearchScreen(kv: Map<String, String?>, dao: WaDao, onBack: () -> Unit) {
    val nav = LocalNav.current
    val me = kv["me"]
    var q by rememberSaveable { mutableStateOf("") }
    val chats by dbQuery<List<ChatRow>>(emptyList()) { dao.chatList() }
    val byJid = remember(chats) { chats.associateBy { it.chat.jid } }
    val results by produceState<List<MessageRow>>(emptyList(), q) {
        val terms = q.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
        if (terms.isEmpty()) { value = emptyList(); return@produceState }
        kotlinx.coroutines.delay(150)
        val match = terms.joinToString(" ") { "$it*" }
        value = withContext(Dispatchers.IO) {
            runCatching {
                dao.searchRaw(androidx.sqlite.db.SimpleSQLiteQuery(
                    """SELECT m.*, COALESCE(NULLIF(k.name,''), NULLIF(k.notify,''), NULLIF(k.verified,'')) AS senderName, NULL AS quoteName
                       FROM msg_fts f JOIN messages m ON m.rowid = f.docid LEFT JOIN contacts k ON k.jid = m.senderJid
                       WHERE msg_fts MATCH ? AND m.chatJid != '0@s.whatsapp.net' ORDER BY m.ts DESC LIMIT 150""", arrayOf(match)))
            }.getOrElse { emptyList() }
        }
    }
    val nameHits = remember(q, chats) {
        val s = q.trim().lowercase()
        if (s.length < 2) emptyList() else chats.filter { displayName(it, it.chat.jid, me).contains(s) }.take(8)
    }
    val accent = LocalAccent.current
    Box(Modifier.fillMaxSize().background(C.bg).shimmerBg(accent)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassIconButton(Ic.back, desc = "Back", onClick = onBack)
                Spacer(Modifier.width(10.dp))
                TextFieldGlass(q, { q = it }, "Search messages and chats", Modifier.weight(1f), autoFocus = true)
            }
            LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(bottom = 40.dp)) {
                if (nameHits.isNotEmpty()) {
                    item { SectionLabel("Chats") }
                    items(nameHits, key = { "c" + it.chat.jid }) { r ->
                        ChatRowItem(r, me, false, emptyMap(), RoundedCornerShape(22.dp)) { nav.chat(r.chat.jid) }
                    }
                }
                if (results.isNotEmpty()) item { SectionLabel("Messages · ${results.size}${if (results.size >= 150) "+" else ""}") }
                items(results, key = { it.msg.id }) { r ->
                    val m = r.msg
                    val cr = byJid[m.chatJid]
                    val cn = displayName(cr, m.chatJid, me)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(20.dp)).tap { nav.chat(m.chatJid, m.id) }
                        .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(cr?.chat?.avatarPath, cn, 44.dp); Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(cn, style = T.body.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(Fmt.time(m.ts), style = T.meta)
                            }
                            val who = if (m.fromMe) "you: " else if (m.chatJid.endsWith("@g.us")) ((r.senderName ?: "").lowercase().let { if (it.isEmpty()) "" else "$it: " }) else ""
                            Text(highlight(who + (m.text ?: ""), q, accent), style = T.body.copy(fontSize = 14.sp), color = C.fg2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (q.isNotBlank() && results.isEmpty() && nameHits.isEmpty()) item {
                    Text("Nothing found", style = T.body, color = C.fg3, modifier = Modifier.padding(24.dp))
                }
            }
        }
    }
}

private fun highlight(text: String, q: String, accent: Color): AnnotatedString {
    val terms = q.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
    // Ausschnitt um den ersten Treffer, damit er in 2 Zeilen sichtbar ist
    val low = text.lowercase()
    val first = terms.mapNotNull { t -> low.indexOf(t).takeIf { it >= 0 } }.minOrNull() ?: 0
    val start = (first - 30).coerceAtLeast(0)
    val shown = (if (start > 0) "…" else "") + text.substring(start)
    val sl = shown.lowercase()
    return buildAnnotatedString {
        append(shown)
        for (t in terms) {
            var i = sl.indexOf(t)
            while (i >= 0) { addStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold), i, i + t.length); i = sl.indexOf(t, i + t.length) }
        }
    }
}

// ======================= Später lesen =======================
@Composable
fun SavedScreen(kv: Map<String, String?>, dao: WaDao, onBack: () -> Unit) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val me = kv["me"]
    val list by dbQuery<List<MessageRow>?>(null) { dao.savedMessages() }
    val chats by dbQuery<Map<String, ChatRow>>(emptyMap()) { dao.chatList().associateBy { it.chat.jid } }
    val accent = LocalAccent.current
    Box(Modifier.fillMaxSize().background(C.bg).shimmerBg(accent)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item { PageHead("Read later", onBack) }
            val l = list
            if (l != null && l.isEmpty()) item {
                Text("Nothing saved yet. Long-press a message → “Read later”.", style = T.body, color = C.fg3, modifier = Modifier.padding(24.dp))
            }
            items(l.orEmpty(), key = { it.msg.id }) { r ->
                val m = r.msg
                val cr = chats[m.chatJid]
                val cn = displayName(cr, m.chatJid, me)
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(20.dp)).tap { nav.chat(m.chatJid, m.id) }
                    .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(cr?.chat?.avatarPath, cn, 44.dp); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("$cn · ${Fmt.time(m.ts)}", style = T.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Fmt.preview(m.kind, m.text, m.seconds), style = T.body.copy(fontSize = 14.sp), color = C.fg2, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.size(40.dp).clip(CircleShape).tap { scope.launch { uiWrite { dao.unsave(m.id) } } }, contentAlignment = Alignment.Center) {
                        Icon(Ic.close, "Remove", tint = C.fg3, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

// ======================= Schnellantworten =======================
@Composable
fun QuickRepliesScreen(onBack: () -> Unit) {
    val list by Prefs.quickReplies.collectAsState()
    var add by remember { mutableStateOf("") }
    val accent = LocalAccent.current
    Box(Modifier.fillMaxSize().background(C.bg).shimmerBg(accent)) {
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item { PageHead("Quick replies", onBack) }
            item { Text("Shown in the chat's “+” menu. Tapping one puts the text into the input field.", style = T.body.copy(fontSize = 14.sp), color = C.fg3, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)) }
            items(list.size, key = { list[it] + it }) { i ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = .05f))
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.bolt, null, tint = accent, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(12.dp))
                    Text(list[i], style = T.body, modifier = Modifier.weight(1f))
                    Box(Modifier.size(40.dp).clip(CircleShape).tap { Prefs.setQuickReplies(list.filterIndexed { j, _ -> j != i }) }, contentAlignment = Alignment.Center) {
                        Icon(Ic.close, "Delete", tint = C.fg3, modifier = Modifier.size(16.dp))
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val doAdd = { if (add.isNotBlank()) { Prefs.setQuickReplies(list + add.trim()); add = "" } }
                    TextFieldGlass(add, { add = it.take(200) }, "New quick reply", Modifier.weight(1f), onDone = doAdd)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(48.dp).clip(CircleShape).background(accent).tap { doAdd() }, contentAlignment = Alignment.Center) {
                        Icon(Ic.plus, "Add", tint = C.onAccent, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

// ======================= Statistik (nur lokale DB) =======================
@Composable
private fun StatCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = .045f))
        .border(1.dp, C.line, RoundedCornerShape(22.dp)).padding(16.dp), content = content)
}

/** Gesendet vs. empfangen als geteilter Balken. */
@Composable
private fun SentRecv(st: Stats) {
    val accent = LocalAccent.current
    val s = st.sent ?: 0; val r = st.recv ?: 0; val tot = (s + r).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column { Text("$s", style = T.h1.copy(fontSize = 24.sp), color = accent); Text("sent", style = T.meta) }
        Column(horizontalAlignment = Alignment.End) { Text("$r", style = T.h1.copy(fontSize = 24.sp)); Text("received", style = T.meta) }
    }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Color.White.copy(alpha = .14f))) {
        if (s > 0) Box(Modifier.weight(s.toFloat() / tot).fillMaxHeight().background(accent))
        if (r > 0) Spacer(Modifier.weight(r.toFloat() / tot))
    }
}

@Composable
private fun MiniFacts(st: Stats) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Fact("${st.voice ?: 0}", "Voice msgs")
        Fact("${(st.voiceSec ?: 0) / 60} min", "Talk time")
        Fact("${st.media ?: 0}", "Media")
        Fact(st.first?.takeIf { it > 0 }?.let { java.text.SimpleDateFormat("MM/yy", java.util.Locale.US).format(java.util.Date(it * 1000)) } ?: "–", "since")
    }
}

@Composable
private fun Fact(v: String, l: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(v, style = T.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFamily = Inter, fontFeatureSettings = "tnum"))
        Text(l, style = T.meta.copy(fontSize = 11.sp))
    }
}

/** Aktivste Zeiten: 24 Balken (0–23 Uhr), höchster in Akzent. */
@Composable
private fun HoursChart(h: List<KeyCount>) {
    val accent = LocalAccent.current
    val arr = IntArray(24).also { a -> h.forEach { if (it.k in 0..23) a[it.k] = it.n } }
    val max = (arr.maxOrNull() ?: 0).coerceAtLeast(1)
    val top = arr.indices.maxByOrNull { arr[it] } ?: 0
    Text("Most active: ${hourLabel(top)} – ${hourLabel(top + 1)}", style = T.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium))
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth().height(70.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (i in 0 until 24) Box(Modifier.weight(1f).fillMaxHeight(arr[i].toFloat() / max * .95f + .05f).clip(RoundedCornerShape(3.dp))
            .background(if (i == top) accent else Color.White.copy(alpha = .22f)))
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("12a", "6a", "12p", "6p", "11p").forEach { Text(it, style = T.meta.copy(fontSize = 10.sp)) }
    }
}

@Composable
private fun RankRow(rank: Int, avatar: String?, name: String, n: Int, max: Int, onClick: (() -> Unit)? = null) {
    val accent = LocalAccent.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).then(if (onClick != null) Modifier.tap(onClick = onClick) else Modifier).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("$rank", style = T.meta.copy(fontSize = 12.sp), modifier = Modifier.width(18.dp))
        Avatar(avatar, name, 30.dp); Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row { Text(name, style = T.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Text("$n", style = T.meta) }
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth(n.toFloat() / max.coerceAtLeast(1)).height(4.dp).clip(CircleShape).background(accent.copy(alpha = .6f)))
        }
    }
}

/** Statistik-Abschnitt in der Chat-Info. */
fun androidx.compose.foundation.lazy.LazyListScope.chatStatsSection(st: Stats?, hours: List<KeyCount>, top: List<Triple<String, String?, Int>>) {
    if (st == null || ((st.sent ?: 0) + (st.recv ?: 0)) == 0) return
    item { SectionLabel("Statistics") }
    item { StatCard { SentRecv(st); MiniFacts(st) } }
    item { StatCard { HoursChart(hours) } }
    if (top.isNotEmpty()) item {
        StatCard {
            Text("Top writers", style = T.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium)); Spacer(Modifier.height(6.dp))
            top.forEachIndexed { i, (n, a, c) -> RankRow(i + 1, a, n, c, top.first().third) }
        }
    }
}

@Composable
fun GlobalStatsScreen(kv: Map<String, String?>, dao: WaDao, onBack: () -> Unit) {
    val nav = LocalNav.current
    val me = kv["me"]
    val st by dbQuery<Stats?>(null) { dao.allStats() }
    val hours by dbQuery<List<KeyCount>>(emptyList()) { dao.myHours() }
    val top by dbQuery<List<Pair<ChatRow?, JidCount>>>(emptyList()) { dao.topChats().map { dao.chatOnce(it.j) to it } }
    val accent = LocalAccent.current
    Box(Modifier.fillMaxSize().background(C.bg).shimmerBg(accent)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item { PageHead("Statistics", onBack) }
            st?.let { s -> item { StatCard { SentRecv(s); MiniFacts(s) } } }
            item { StatCard { Text("When you write", style = T.meta.copy(fontSize = 12.sp)); Spacer(Modifier.height(6.dp)); HoursChart(hours) } }
            if (top.isNotEmpty()) item {
                StatCard {
                    Text("Top chats", style = T.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium)); Spacer(Modifier.height(6.dp))
                    top.forEachIndexed { i, (r, jc) -> RankRow(i + 1, r?.chat?.avatarPath, displayName(r, jc.j, me), jc.n, top.first().second.n) { nav.chat(jc.j) } }
                }
            }
        }
    }
}

private fun hourLabel(h: Int): String { val x = h % 24; return when { x == 0 -> "12 am"; x < 12 -> "$x am"; x == 12 -> "12 pm"; else -> "${x - 12} pm" } }
