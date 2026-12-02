@file:OptIn(ExperimentalSharedTransitionApi::class)

package dev.waremake.app.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import dev.waremake.app.Cmd
import dev.waremake.app.data.AppDb
import dev.waremake.app.data.DbVersion
import dev.waremake.app.data.KvEntity
import dev.waremake.app.data.WaDao
import dev.waremake.app.node.NodeService
import kotlinx.coroutines.launch
import kotlin.math.hypot

/** Verbindung UI → NodeService (anderer Prozess) per Messenger. Befehle werden gepuffert, bis die Bindung steht. */
class ServiceLink(private val ctx: Context) {
    private var messenger: Messenger? = null
    private val pending = ArrayList<Message>()
    private var bound = false

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            messenger = Messenger(binder)
            android.util.Log.i("WA-UI", "service verbunden, ${pending.size} wartende Befehle")
            pending.forEach { safeSend(it) }; pending.clear()
        }
        override fun onServiceDisconnected(name: ComponentName?) { messenger = null }
    }

    fun bind() { if (!bound) bound = ctx.bindService(Intent(ctx, NodeService::class.java), conn, Context.BIND_AUTO_CREATE) }
    fun unbind() { if (bound) { ctx.unbindService(conn); bound = false; messenger = null } }

    fun send(what: Int, fill: Bundle.() -> Unit = {}) {
        // Demo mode: nothing ever reaches WhatsApp. Text/reactions are written into demo.db only.
        if (Demo.on.value) { demoCommand(what, Bundle().apply(fill)); return }
        val m = Message.obtain(null, what).apply { data = Bundle().apply(fill) }
        val ms = messenger
        android.util.Log.i("WA-UI", "befehl $what (gebunden=${ms != null})")
        if (ms == null) pending += m else safeSend(m)
    }

    private fun demoCommand(what: Int, b: Bundle) {
        val dao = AppDb.demo(ctx).dao()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            val now = System.currentTimeMillis() / 1000
            when (what) {
                Cmd.SEND_TEXT -> {
                    val jid = b.getString("jid") ?: return@launch; val text = b.getString("text") ?: return@launch
                    dao.insertMessage(dev.waremake.app.data.MessageEntity("DEMOSENT$now${(0..999).random()}", jid, true, null, now, "text", text, status = 4))
                    dao.chat(jid)?.let { dao.upsertChat(it.copy(lastTs = now, lastText = text, lastFromMe = true, unread = 0)) }
                }
                Cmd.REACT -> {
                    val id = b.getString("id") ?: return@launch; val e = b.getString("emoji").orEmpty()
                    if (e.isEmpty()) dao.delReaction(id, "me") else dao.putReaction(dev.waremake.app.data.ReactionEntity(id, "me", e, System.currentTimeMillis()))
                }
                else -> return@launch
            }
            DbVersion.v.value++
        }
    }

    private fun safeSend(m: Message) { try { messenger?.send(m) } catch (e: RemoteException) { android.util.Log.w("WA-UI", "send fehlgeschlagen", e); pending += m } }
}

class MainActivity : ComponentActivity() {
    lateinit var link: ServiceLink
    private val openChatFromIntent = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        Demo.init(this)
        link = ServiceLink(this)
        NodeService.start(this)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        openChatFromIntent.value = intent?.getStringExtra("chat")
        setContent { Root(link, openChatFromIntent) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra("chat")?.let { openChatFromIntent.value = it }
    }

    override fun onStart() { super.onStart(); NodeService.start(this); link.bind(); DbVersion.v.value++ }
    override fun onStop() { link.unbind(); super.onStop() }
}

@Composable
private fun Root(link: ServiceLink, fromIntent: MutableState<String?>) {
    val ctx = LocalContext.current
    val demo by Demo.on.collectAsState()
    val dao = remember(demo) { if (demo) AppDb.demo(ctx).dao() else AppDb.get(ctx).dao() }
    var demoReady by remember(demo) { mutableStateOf(!demo) }
    LaunchedEffect(demo) {
        if (demo) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dev.waremake.app.data.DemoData.ensure(ctx, dao) }; demoReady = true }
        DbVersion.v.value++; DbVersion.kv.value++
    }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(4000); Updater.check(ctx, manual = false) }   // quiet, max. once per day
    val ts by Prefs.textScale.collectAsState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val reduced = remember { reducedMotion(ctx) }
    val accentTarget by Prefs.accent.collectAsState()
    val accent by animateColorAsState(accentTarget, tween(if (reduced) 0 else 520, easing = EaseOut), label = "accent")

    // Akzentfarbe ändern: neue Farbe breitet sich als Kreis vom angetippten Farbkreis aus (520 ms easeOut)
    var revealCenter by remember { mutableStateOf(Offset.Zero) }
    var revealColor by remember { mutableStateOf(Color.Transparent) }
    val reveal = remember { Animatable(1f) }
    var revealKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(revealKey) { if (revealKey > 0 && !reduced) { reveal.snapTo(0f); reveal.animateTo(1f, tween(520, easing = EaseOut)) } }

    CompositionLocalProvider(LocalAccent provides accent, LocalReducedMotion provides reduced,
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, density.fontScale * ts)) {
        MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = C.bg, surface = C.bg, onSurface = C.fg)) {
            val kver by DbVersion.kv.collectAsState()
            val kvList by dbQuery<List<KvEntity>?>(null, kver) { dao.kvAll() }
            val kv = kvList?.associate { it.k to it.v } ?: emptyMap()
            val registered = kv["registered"] == "1"
            var sawLogin by remember { mutableStateOf(false) }
            var showSuccess by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(kvList == null, registered) {
                if (kvList != null && !registered) sawLogin = true
                if (registered && sawLogin) { showSuccess = true; sawLogin = false }
            }
            ErrorToasts(kv["lastError"])
            Box(Modifier.fillMaxSize().background(C.bg)) { key(demo) {
                when {
                    kvList == null || !demoReady -> {}
                    !registered -> LoginScreen(kv, link)
                    showSuccess -> LoginSuccess { showSuccess = false }
                    else -> MainNav(kv, dao, link, fromIntent) { c, col -> revealCenter = c; revealColor = col; revealKey++ }
                }
                UpdateDialog()
            }
                if (reveal.value < 1f) Canvas(Modifier.fillMaxSize()) {
                    val maxR = hypot(size.width, size.height)
                    drawCircle(revealColor.copy(alpha = .28f * (1f - reveal.value)), maxR * reveal.value, revealCenter)
                }
            }
        }
    }
}

private data class Screen(val chat: String?, val archived: Boolean, val info: Boolean, val page: String?, val focus: String?)

@Composable
private fun MainNav(kv: Map<String, String?>, dao: WaDao, link: ServiceLink, fromIntent: MutableState<String?>, onReveal: (Offset, Color) -> Unit) {
    var chat by rememberSaveable { mutableStateOf<String?>(null) }
    var archived by rememberSaveable { mutableStateOf(false) }
    var info by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    var focus by rememberSaveable { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableStateOf(Tab.Chats) }
    val fi by fromIntent
    LaunchedEffect(fi) { if (fi != null) { chat = fi; info = false; focus = null; fromIntent.value = null } }
    LaunchedEffect(chat) { link.send(Cmd.OPEN_CHAT) { putString("jid", chat) } }
    val nav = remember {
        object : Nav {
            override fun chat(jid: String, focus0: String?) { chat = jid; focus = focus0; info = false }
            override fun info() { info = true }
            override fun page(name: String) { page = name }
            override fun back() { when { info -> info = false; chat != null -> { chat = null; focus = null }; page != null -> page = null; else -> archived = false } }
        }
    }
    BackHandler(chat != null || archived || page != null) { nav.back() }

    CompositionLocalProvider(LocalNav provides nav) {
    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedScope provides this) {
            AnimatedContent(Screen(chat, archived, info, page, focus), transitionSpec = {
                // alt/neu gleichzeitig überblenden, neu von Scale 0,985
                (fadeIn(tween(ENTER_MS, easing = EaseOut)) + scaleIn(tween(ENTER_MS, easing = EaseOut), initialScale = .985f)) togetherWith
                    fadeOut(tween(EXIT_MS, easing = EaseIn))
            }, label = "screen") { s ->
                CompositionLocalProvider(LocalAnimScope provides this) {
                    when {
                        s.chat != null && s.info -> ChatInfoScreen(s.chat, kv, dao, onBack = { nav.back() }) { j -> nav.chat(j) }
                        s.chat != null -> ChatScreen(s.chat, kv, dao, link, s.focus, onInfo = { nav.info() }) { nav.back() }
                        s.page == "search" -> SearchScreen(kv, dao) { nav.back() }
                        s.page == "saved" -> SavedScreen(kv, dao) { nav.back() }
                        s.page == "quick" -> QuickRepliesScreen { nav.back() }
                        s.page == "stats" -> GlobalStatsScreen(kv, dao) { nav.back() }
                        s.page == "customize" -> CustomizeScreen { nav.back() }
                        s.archived -> Box(Modifier.fillMaxSize().shimmerBg(LocalAccent.current)) {
                            ChatsTab(kv, dao, groups = false, onOpen = { chat = it }, link = link, archived = true, onBack = { archived = false })
                        }
                        else -> MainScaffold(tab, { tab = it }, kv, dao, link, onOpen = { chat = it }, onArchived = { archived = true }, onReveal = onReveal)
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun ErrorToasts(lastError: String?) {
    val ctx = LocalContext.current
    // lastError bleibt in der DB stehen ("Text|Zeitstempel"). Nur Fehler zeigen, die NACH dem Öffnen entstanden sind –
    // sonst kommt beim Start ein alter Fehler als Toast (Bug 2026-11-30 22:05).
    val openedAt = remember { System.currentTimeMillis() }
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lastError) {
        val at = lastError?.substringAfterLast('|')?.toLongOrNull() ?: 0L
        if (lastError != null && lastError != shown && at >= openedAt - 2000) {
            shown = lastError
            Toast.makeText(ctx, lastError.substringBefore('|'), Toast.LENGTH_LONG).show()
        }
    }
}
