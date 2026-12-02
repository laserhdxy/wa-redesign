@file:OptIn(ExperimentalSharedTransitionApi::class)

package dev.waremake.app.ui

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import dev.waremake.app.Cmd
import dev.waremake.app.Fmt
import dev.waremake.app.data.*
import dev.waremake.app.node.NodeService
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import kotlin.math.PI
import kotlin.math.sin

// ======================= Shared Element (Profilbild Liste ↔ Chat-Kopf) =======================
val LocalSharedScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalAnimScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

@Composable
fun Modifier.sharedAvatar(jid: String): Modifier {
    val s = LocalSharedScope.current ?: return this
    val a = LocalAnimScope.current ?: return this
    if (LocalReducedMotion.current) return this
    return with(s) { this@sharedAvatar.sharedElement(rememberSharedContentState("av-$jid"), a, boundsTransform = { _, _ -> tween(320, easing = EaseInOut) }) }
}

/** Zeilen erscheinen 30 ms versetzt (max. 12), von 8 dp unten + Fade, 280 ms easeOut. Schon gezeigte nicht nochmal. */
@Composable
fun Modifier.enter(index: Int, id: String, shown: MutableSet<String>): Modifier {
    val reduced = LocalReducedMotion.current
    val first = remember(id) { id !in shown && index <= 12 && !reduced }
    val a = remember(id) { Animatable(if (first) 0f else 1f) }
    LaunchedEffect(id) {
        shown += id
        if (first) { delay(30L * index); a.animateTo(1f, tween(280, easing = EaseOut)) }
    }
    val d = LocalDensity.current
    return graphicsLayer { alpha = a.value; translationY = (1 - a.value) * with(d) { 8.dp.toPx() } }
}

// ======================= Hilfen =======================
fun displayName(row: ChatRow?, jid: String, me: String?): String =
    (if (jid == me) "you (note to self)"
    else row?.chat?.name?.takeIf { it.isNotBlank() } ?: row?.contactName ?: Fmt.phone(jid)).lowercase()

fun soon(ctx: android.content.Context, what: String) = Toast.makeText(ctx, ctx.getString(dev.waremake.app.R.string.soon, what), Toast.LENGTH_SHORT).show()

enum class Tab(val label: String, val icon: ImageVector) {
    Chats("Chats", Ic.chats), Gruppen("Groups", Ic.groups), Anrufe("Calls", Ic.calls), Status("Status", Ic.status), Ich("Me", Ic.settings)
}

/** Hintergrund-Schimmer oben links: Akzent @ 20 % → transparent (ca. 110 % × 45 %). */
fun Modifier.shimmerBg(accent: Color) = drawBehind {
    drawRect(C.bg)
    val r = size.width * 0.55f
    scale(1f, (size.height * 0.225f) / r, pivot = Offset(size.width * .15f, -size.height * .05f)) {
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = .20f), Color.Transparent), Offset(size.width * .15f, -size.height * .05f), r), r, Offset(size.width * .15f, -size.height * .05f))
    }
}

// ======================= Haupt-Gerüst mit Tabs + Navi-Pille =======================
@Composable
fun MainScaffold(
    tab: Tab, onTab: (Tab) -> Unit, kv: Map<String, String?>, dao: WaDao, link: ServiceLink,
    onOpen: (String) -> Unit, onArchived: () -> Unit, onReveal: (Offset, Color) -> Unit,
) {
    val accent = LocalAccent.current
    val haze = remember { HazeState() }
    val hidden by Prefs.hiddenTabs.collectAsState()
    LaunchedEffect(hidden, tab) { if (tab.name in hidden) onTab(Tab.Chats) }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().haze(haze).shimmerBg(accent)) {
            AnimatedContent(tab, transitionSpec = {
                fadeIn(tween(ENTER_MS, easing = EaseOut)) togetherWith fadeOut(tween(EXIT_MS, easing = EaseIn))
            }, label = "tab") { t ->
                when (t) {
                    Tab.Chats -> ChatsTab(kv, dao, groups = false, onOpen = onOpen, link = link)
                    Tab.Gruppen -> ChatsTab(kv, dao, groups = true, onOpen = onOpen, link = link)
                    Tab.Anrufe -> CallsTab(kv, dao)
                    Tab.Status -> StatusTab(kv, dao)
                    Tab.Ich -> SettingsTab(kv, dao, link, onArchived, onReveal)
                }
            }
        }
        CompositionLocalProvider(LocalHaze provides haze) {
            NavPill(tab, onTab, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 16.dp))
        }
    }
}

@Composable
fun NavPill(tab: Tab, onTab: (Tab) -> Unit, modifier: Modifier) {
    val accent = LocalAccent.current
    val hidden by Prefs.hiddenTabs.collectAsState()
    val tabs = Tab.entries.filter { it == Tab.Chats || it == Tab.Ich || it.name !in hidden }
    val idx = tabs.indexOf(tab).coerceAtLeast(0)
    val pos = remember { Animatable(idx.toFloat()) }
    var from by remember { mutableFloatStateOf(idx.toFloat()) }
    val reduced = LocalReducedMotion.current
    LaunchedEffect(idx, tabs.size) {
        from = pos.value
        if (reduced) pos.snapTo(idx.toFloat()) else pos.animateTo(idx.toFloat(), tween(320, easing = EaseInOut))
    }
    Glass(modifier.fillMaxWidth().height(68.dp), CircleShape) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
            val w = maxWidth / tabs.size
            val dist = kotlin.math.abs(idx - from).coerceAtLeast(0.001f)
            val frac = (kotlin.math.abs(pos.value - from) / dist).coerceIn(0f, 1f)
            val stretch = 1f + 0.12f * sin(PI * frac).toFloat()
            // Indikator: EIN wanderndes Element, streckt sich unterwegs auf ScaleX 1,12
            Box(Modifier.offset(x = w * pos.value).width(w).fillMaxHeight().graphicsLayer { scaleX = stretch }
                .clip(CircleShape).background(accent.copy(alpha = .18f)))
            Row(Modifier.fillMaxSize()) {
                tabs.forEach { t ->
                    val on = t == tab
                    val col by animateColorAsState(if (on) accent else C.fg2, tween(240), label = "c")
                    Column(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).tap { onTab(t) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(t.icon, t.label, tint = col, modifier = Modifier.size(22.dp))
                            if (t == Tab.Status) Icon(Ic.statusDot, null, tint = col, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(t.label, style = T.nav, color = col)
                    }
                }
            }
        }
    }
}

@Composable
fun ScreenHead(title: String, kicker: String? = null, right: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (kicker != null) Text(kicker, style = T.label, maxLines = 1)
            Text(title, style = T.h1)
        }
        right()
    }
}

// ======================= Chats / Gruppen =======================
@Composable
fun ChatsTab(kv: Map<String, String?>, dao: WaDao, groups: Boolean, onOpen: (String) -> Unit, link: ServiceLink, archived: Boolean = false, onBack: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val me = kv["me"]
    val all by dbQuery<List<ChatRow>?>(null) { dao.chatList() }
    val contacts = emptyMap<String, String>()
    // Profilbilder vorab im Hintergrund dekodieren → beim Scrollen nur noch Cache-Treffer
    LaunchedEffect(all?.size) { all?.let { l -> withContext(Dispatchers.IO) { l.forEach { preloadAvatar(it.chat.avatarPath) } } } }
    val list = all?.filter { r ->
        val g = r.chat.jid.endsWith("@g.us")
        r.chat.archived == archived && (archived || g == groups)
    }
    // Filter-Chips + eigene Ordner (nicht im Archiv)
    val scope = rememberCoroutineScope()
    var filter by rememberSaveable(groups) { mutableStateOf("all") }
    val folders by dbQuery<List<FolderEntity>>(emptyList()) { dao.folders() }
    val folderJids by dbQuery<Map<Long, Set<String>>>(emptyMap()) { dao.folderChats().groupBy { it.folderId }.mapValues { e -> e.value.map { it.jid }.toSet() } }
    val mediaJids by dbQuery<Set<String>>(emptySet(), filter == "media") { if (filter == "media") dao.mediaChats().toSet() else emptySet() }
    if (filter.startsWith("f") && folders.none { "f${it.id}" == filter }) filter = "all"
    val filtered = list?.let { applyFilter(it, filter, mediaJids, folderJids) }
    val pinned = filtered?.filter { it.chat.pinned > 0 }?.sortedByDescending { it.chat.pinned }.orEmpty()
    val rest = filtered?.filter { it.chat.pinned <= 0 }.orEmpty()
    val shown = remember { mutableSetOf<String>() }
    var actionsFor by remember { mutableStateOf<ChatRow?>(null) }
    var newFolderFor by remember { mutableStateOf<String?>(null) }
    var folderMenu by remember { mutableStateOf<ChatFilter.Folder?>(null) }
    val actions = RowActions(
        onLong = { actionsFor = it },
        onPin = { r -> scope.launch { uiWrite { dao.setPinned(r.chat.jid, if (r.chat.pinned > 0) 0 else System.currentTimeMillis() / 1000) } } },
        onArchive = { r -> scope.launch { uiWrite { dao.setArchived(r.chat.jid, !r.chat.archived) } }
            Toast.makeText(ctx, if (r.chat.archived) "Unarchived" else "Archived", Toast.LENGTH_SHORT).show() },
    )

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 130.dp)) {
        item("head") {
            if (onBack != null) Row(Modifier.statusBarsPadding().padding(start = 12.dp, top = 12.dp)) { GlassIconButton(Ic.back, desc = "Back", onClick = onBack) }
            val appName by Prefs.appName.collectAsState()
            val demoOn by Demo.on.collectAsState()
            ScreenHead(if (archived) "Archived" else if (groups) "Groups" else "Chats", kicker = if (archived) null else appName.uppercase() + if (demoOn) " · DEMO" else "") {
                if (!archived) ConnectionPill(kv["state"]) { NodeService.start(ctx, NodeService.ACTION_RESTART) }
            }
            if (!archived) {
                val fs = buildList {
                    add(ChatFilter.All); add(ChatFilter.Unread); add(ChatFilter.Unanswered); add(ChatFilter.Media)
                    if (!groups) add(ChatFilter.Unknown)
                    folders.forEach { add(ChatFilter.Folder(it.id, it.name)) }
                }
                FilterChips(fs, filter, { filter = it.key }, { folderMenu = it }) { newFolderFor = "" }
                Spacer(Modifier.height(8.dp))
            }
        }
        if (list == null || (all!!.isEmpty() && kv["state"] != "closed")) {
            // Skeleton, bis die Chats da sind (direkt nach der Kopplung)
            items(7) { i -> SkeletonRow(listOf(.46f, .32f, .58f, .40f, .52f, .36f, .44f)[i]) }
        } else {
            if (filtered.isNullOrEmpty()) item("empty") {
                Text(if (archived) "No archived chats" else if (filter != "all") "No chats in this filter" else "No chats yet", style = T.body, color = C.fg3, modifier = Modifier.padding(24.dp))
            }
            if (pinned.isNotEmpty()) item("pinned") {
                Column(Modifier.padding(horizontal = 8.dp).enter(0, "pinned", shown).fillMaxWidth()
                    .border(1.dp, C.line2, RoundedCornerShape(26.dp)).padding(4.dp)) {
                    pinned.forEachIndexed { i, r ->
                        if (i > 0) Box(Modifier.padding(start = 86.dp, end = 12.dp).fillMaxWidth().height(1.dp).background(C.line))
                        SwipeRow(true, r.chat.archived, { actions.onPin(r) }, { actions.onArchive(r) }) {
                            ChatRowItem(r, me, groups, contacts, RoundedCornerShape(22.dp), onLong = { actions.onLong(r) }) { onOpen(r.chat.jid) }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            chatRows(rest, shown, pinned.size, me, groups, contacts, onOpen, actions)
        }
    }
    ChatActions(actionsFor, me, dao, onDismiss = { actionsFor = null }) { j -> actionsFor = null; newFolderFor = j }
    FolderNameDialog(newFolderFor != null, onDismiss = { newFolderFor = null }) { name ->
        val j = newFolderFor
        newFolderFor = null
        scope.launch { uiWrite { val id = dao.addFolder(FolderEntity(name = name, ord = folders.size)); if (!j.isNullOrEmpty()) dao.putFolderChat(FolderChatEntity(id, j)) } }
    }
    FolderMenu(folderMenu, dao, onDismiss = { folderMenu = null }) { filter = "all" }
}

class RowActions(val onLong: (ChatRow) -> Unit, val onPin: (ChatRow) -> Unit, val onArchive: (ChatRow) -> Unit)

private fun LazyListScope.chatRows(rest: List<ChatRow>, shown: MutableSet<String>, off: Int, me: String?, groups: Boolean, contacts: Map<String, String>, onOpen: (String) -> Unit, actions: RowActions) {
    items(rest.size, key = { rest[it].chat.jid }) { i ->
        val r = rest[i]
        Box(Modifier.animateItem().enter(i + off + 1, r.chat.jid, shown)) {
            SwipeRow(false, r.chat.archived, { actions.onPin(r) }, { actions.onArchive(r) }) {
                Box(Modifier.padding(horizontal = 8.dp)) {
                    ChatRowItem(r, me, groups, contacts, RoundedCornerShape(22.dp), onLong = { actions.onLong(r) }) { onOpen(r.chat.jid) }
                }
            }
        }
    }
}

@Composable
fun ChatRowItem(r: ChatRow, me: String?, groups: Boolean, contacts: Map<String, String>, shape: RoundedCornerShape, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = r.chat
    val name = displayName(r, c.jid, me)
    val unread = c.unread > 0
    Row(Modifier.fillMaxWidth().clip(shape).tap(onClick = onClick, onLong = onLong).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(c.avatarPath, name, 58.dp, Modifier.sharedAvatar(c.jid))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = T.body.copy(fontSize = 17.sp, fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Medium),
                color = if (unread) C.fg else C.fg.copy(alpha = .86f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (unread) UnreadDot()
    }
}

// ======================= Anrufe =======================
@Composable
fun CallsTab(kv: Map<String, String?>, dao: WaDao) {
    val ctx = LocalContext.current
    val calls by dbQuery<List<CallEntity>>(emptyList()) { dao.calls() }
    val names by dbQuery<Map<String, Pair<String, String?>>>(emptyMap(), calls) {
        calls.map { it.jid }.distinct().associateWith { j -> dao.chatOnce(j).let { displayName(it, j, kv["me"]) to it?.chat?.avatarPath } }
    }
    val shown = remember { mutableSetOf<String>() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 130.dp)) {
        item { ScreenHead("Calls") }
        if (calls.isEmpty()) item {
            Text("No calls yet. New calls will show up here.", style = T.body, color = C.fg3, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
        }
        items(calls.size, key = { calls[it].id }) { i ->
            val c = calls[i]
            val (name, av) = names[c.jid] ?: (Fmt.phone(c.jid) to null)
            val missed = c.status != "accept"
            Row(Modifier.padding(horizontal = 8.dp).enter(i, c.id, shown).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(av, name, 58.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, style = T.body.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium), color = if (missed) C.danger else C.fg.copy(alpha = .86f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ic.callIn, null, tint = if (missed) C.danger else C.fg3, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text((if (c.video) "Video · " else "") + Fmt.time(c.ts) + (if (Fmt.time(c.ts).contains(':')) "" else ", " + Fmt.clock(c.ts)), style = T.meta.copy(fontSize = 13.sp))
                    }
                }
                GlassIconButton(Ic.calls, 42.dp, "Call $name") { soon(ctx, "Calling") }
            }
        }
    }
}

// ======================= Status (kein eigener Status) =======================
@Composable
fun StatusTab(kv: Map<String, String?>, dao: WaDao) {
    var ver by remember { mutableIntStateOf(0) }
    val stories by dbQuery<List<StoryEntity>>(emptyList(), ver) { dao.stories(System.currentTimeMillis() / 1000 - 86400) }
    val bySender = stories.groupBy { it.sender }
    val info by dbQuery<Map<String, Pair<String, String?>>>(emptyMap(), stories) {
        bySender.keys.associateWith { j -> dao.chatOnce(j).let { r -> (r?.chat?.name ?: r?.contactName ?: dao.contact(j)?.let { it.name ?: it.notify } ?: Fmt.phone(j)).lowercase() to r?.chat?.avatarPath } }
    }
    val fresh = bySender.filter { (_, l) -> l.any { !it.seen } }
    val seen = bySender.filter { (_, l) -> l.all { it.seen } }
    var open by remember { mutableStateOf<List<StoryEntity>?>(null) }
    val scope = rememberCoroutineScope()
    val shown = remember { mutableSetOf<String>() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 130.dp)) {
        item { ScreenHead("Status") }
        if (bySender.isEmpty()) item {
            Text("No status updates right now. New ones appear here as soon as your contacts post something.", style = T.body, color = C.fg3, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
        }
        listOf("New" to fresh, "Seen" to seen).forEach { (label, group) ->
            if (group.isNotEmpty()) {
                item("l-$label") { SectionLabel(label) }
                val keys = group.keys.toList()
                items(keys.size, key = { "$label-${keys[it]}" }) { i ->
                    val j = keys[i]; val l = group[j]!!
                    val (name, av) = info[j] ?: (Fmt.phone(j) to null)
                    Row(Modifier.padding(horizontal = 8.dp).enter(i, "$label-$j", shown).fillMaxWidth().clip(RoundedCornerShape(22.dp))
                        .tap { open = l.sortedBy { it.ts }; scope.launch { dao.markStoriesSeen(j); delay(600); ver++ } }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        // Ring folgt der Bildform
                        Box(Modifier.border(2.dp, if (label == "New") LocalAccent.current else C.fg3.copy(alpha = .5f), RoundedCornerShape(30)).padding(4.dp)) {
                            Avatar(av, name, 52.dp)
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(name, style = T.body.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                            Text(Fmt.clock(l.maxOf { it.ts }) + if (l.size > 1) " · ${l.size} updates" else "", style = T.meta.copy(fontSize = 13.sp))
                        }
                    }
                }
            }
        }
    }
    open?.let { l ->
        AlertDialog(onDismissRequest = { open = null }, confirmButton = { TextButton({ open = null }) { Text("Close") } },
            containerColor = Color(0xFF16181C), title = { Text(info[l.first().sender]?.first ?: "", style = T.body.copy(fontWeight = FontWeight.SemiBold)) },
            text = { Column { l.forEach { Text(Fmt.clock(it.ts) + "  " + Fmt.preview(it.kind, it.text, 0), style = T.body, modifier = Modifier.padding(vertical = 4.dp)) } } })
    }
}


// ======================= Ich / Einstellungen =======================
@Composable
fun SettingsTab(kv: Map<String, String?>, dao: WaDao, link: ServiceLink, onArchived: () -> Unit, onReveal: (Offset, Color) -> Unit) {
    val ctx = LocalContext.current
    val accent = LocalAccent.current
    val ga by Prefs.glassAlpha.collectAsState()
    val gb by Prefs.glassBlur.collectAsState()
    val grad by Prefs.chatGradient.collectAsState()
    val me = kv["me"]
    val meRow by dbQuery<ChatRow?>(null, me) { me?.let { dao.chatOnce(it) } }
    val archived by dbQuery(0) { dao.archivedCount() }
    var confirmLogout by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val batteryOk = remember(tick) { ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName) }
    val shown = remember { mutableSetOf<String>() }
    val demoOn by Demo.on.collectAsState()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 130.dp)) {
        item { ScreenHead("Settings") }
        item {
            SCard(Modifier.enter(1, "prof", shown)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(meRow?.chat?.avatarPath, kv["meName"] ?: "You", 56.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(kv["meName"]?.takeIf { it != "~" } ?: "You", style = T.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
                        Text(me?.let { maskPhone(it) } ?: "", style = T.body.copy(fontSize = 13.sp, fontFeatureSettings = "tnum", fontFamily = Inter), color = C.fg3)
                    }
                }
            }
        }
        if (demoOn) item {
            SCard(Modifier.enter(1, "demo", shown)) {
                SRow(Ic.alert, "Demo mode is on", "Invented chats for screenshots. Your real chats are untouched. Tap to exit.", onClick = {
                    Demo.set(ctx, false); Toast.makeText(ctx, "Demo mode off", Toast.LENGTH_SHORT).show()
                }) { Chev() }
            }
        }
        item { SectionLabel("Appearance") }
        item {
            SCard(Modifier.enter(2, "look", shown)) {
                val nav = LocalNav.current
                SRow(Ic.image, "Customize", "Icon, name, any accent color, chat background, text size, tabs", onClick = { nav.page("customize") }) { Chev() }
                Text("Accent color", style = T.body.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Medium), modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 10.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    ACCENTS.forEach { (n, c) ->
                        var center by remember { mutableStateOf(Offset.Zero) }
                        Column(Modifier.tap { if (c != accent) { onReveal(center, c); Prefs.setAccent(c) } }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(36.dp).onGloballyPositioned { center = it.boundsInRoot().center }
                                .border(2.dp, if (c == accent) Color.White else Color.Transparent, CircleShape).padding(4.dp).clip(CircleShape).background(c))
                            Spacer(Modifier.height(4.dp))
                            Text(n, style = T.meta.copy(fontSize = 11.sp), color = if (c == accent) C.fg else C.fg3)
                        }
                    }
                }
                SliderRow("Glass opacity", "${(ga * 100).toInt()} %", ga, 0.05f..0.90f) { Prefs.setGlassAlpha(it) }
                SliderRow("Glass blur", "${gb.toInt()} dp", gb, 0f..40f) { Prefs.setGlassBlur(it) }
                SRow(Ic.drop, "Chat color from profile photo", "Soft gradient at the top of the chat") { Toggle(grad) { Prefs.setChatGradient(it) } }
            }
        }
        item { SectionLabel("Chats") }
        item {
            SCard(Modifier.enter(3, "chats", shown)) {
                val nav = LocalNav.current
                SRow(Ic.search, "Search", "Search chats and messages", onClick = { nav.page("search") }) { Chev() }
                SRow(Ic.chart, "Statistics", "Sent, received, top chats", onClick = { nav.page("stats") }) { Chev() }
                SRow(Ic.bookmark, "Read later", "Saved messages", onClick = { nav.page("saved") }) { Chev() }
                SRow(Ic.bolt, "Quick replies", "In the chat's “+” menu", onClick = { nav.page("quick") }) { Chev() }
                val tb by Prefs.timeInBubble.collectAsState()
                SRow(Ic.clock, "Time in bubble", "Compact, time and read line inside the message") { Toggle(tb) { Prefs.setTimeInBubble(it) } }
                val sk by Prefs.softKeyboard.collectAsState()
                SRow(Ic.keyboard, "Smooth keyboard animation", "Messages glide with the keyboard") { Toggle(sk) { Prefs.setSoftKeyboard(it) } }
                SRow(Ic.archive, "Archived", null, onClick = onArchived) {
                    if (archived > 0) Text("$archived", style = T.meta.copy(fontSize = 13.sp), modifier = Modifier.padding(end = 6.dp))
                    Chev()
                }
                SRow(Ic.link, "Third-party chats", null, onClick = { soon(ctx, "Third-party chats") }) { Chev() }
            }
        }
        item { SectionLabel("Notifications") }
        item {
            SCard(Modifier.enter(4, "notif", shown)) {
                SRow(Ic.bell, "Sounds and preview", "Messages, groups, calls", onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                }) { Chev() }
            }
        }
        item { SectionLabel("Connection") }
        item {
            SCard(Modifier.enter(5, "conn", shown)) {
                val st = kv["state"]
                SRow(Ic.wifi, "Linked as a device", "Runs entirely on this phone") {
                    Text(when (st) { "open" -> "Connected"; "closed" -> "Disconnected"; "crashed" -> "Stopped"; else -> "Connecting …" },
                        style = T.body.copy(fontSize = 14.sp), color = if (st == "open") C.ok else if (st == "closed" || st == "crashed") C.danger else C.amber)
                }
                if (!batteryOk) SRow(Ic.battery, "Exclude from battery optimization", "Keeps the connection alive in the background", onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)))
                }) { Chev() }
                SRow(Ic.logout, "Log out", "Remove this device from WhatsApp", danger = true, onClick = { confirmLogout = true }) {}
            }
        }
        item { SectionLabel("About") }
        item {
            SCard(Modifier.enter(6, "about", shown)) {
                val scope = rememberCoroutineScope()
                val upd by Updater.state.collectAsState()
                SRow(Ic.bolt, "Check for updates", if (upd is Updater.State.Checking) "Checking …" else "Looks for a new release on GitHub", onClick = {
                    scope.launch { Updater.check(ctx, manual = true) }
                }) { Chev() }
                val appName by Prefs.appName.collectAsState()
                var taps by remember { mutableIntStateOf(0) }
                var lastTap by remember { mutableLongStateOf(0L) }
                SRow(Ic.chats, appName, "Version ${dev.waremake.app.BuildConfig.VERSION_NAME}", onClick = {
                    // hidden switch: 7 quick taps toggle demo mode (separate demo database)
                    val t = System.currentTimeMillis(); taps = if (t - lastTap < 600) taps + 1 else 1; lastTap = t
                    if (taps in 4..6) Toast.makeText(ctx, "${7 - taps} more …", Toast.LENGTH_SHORT).show()
                    if (taps >= 7) { taps = 0; val on = !Demo.on.value; Demo.set(ctx, on); Toast.makeText(ctx, if (on) "Demo mode on" else "Demo mode off", Toast.LENGTH_SHORT).show() }
                }) {}
            }
        }
    }
    if (confirmLogout) AlertDialog(onDismissRequest = { confirmLogout = false }, containerColor = Color(0xFF16181C),
        title = { Text("Log out?", style = T.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp)) },
        text = { Text("The app is removed as a linked device and all chats on this phone are deleted. You will need to link again afterwards.", style = T.body) },
        confirmButton = { TextButton({ confirmLogout = false; link.send(Cmd.LOGOUT) }) { Text("Log out", color = C.danger) } },
        dismissButton = { TextButton({ confirmLogout = false }) { Text("Cancel", color = C.fg) } })
}

fun maskPhone(jid: String): String {
    val d = jid.substringBefore('@')
    return if (d.length > 8) "+${d.take(2)} ${d.substring(2, 5)} ••• ${d.takeLast(4)}" else "+$d"
}

@Composable
fun SCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.card).border(1.dp, C.line, RoundedCornerShape(22.dp)), content = content)
}

@Composable
fun Chev() = Icon(Ic.chev, null, tint = C.fg3, modifier = Modifier.size(18.dp))

@Composable
fun SRow(icon: ImageVector, title: String, sub: String?, danger: Boolean = false, onClick: (() -> Unit)? = null, right: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.tap(onClick = onClick) else Modifier).drawBehind {
        drawLine(C.line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
    }.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (danger) C.danger else C.fg2, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = T.body.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Medium), color = if (danger) C.danger else C.fg)
            if (sub != null) Text(sub, style = T.body.copy(fontSize = 13.sp), color = C.fg3)
        }
        right()
    }
}

@Composable
fun SliderRow(title: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().drawBehind { drawLine(C.line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(title, style = T.body.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
            Text(value, style = T.meta.copy(fontSize = 13.sp))
        }
        AppSlider(v, range, onChange)
    }
}
