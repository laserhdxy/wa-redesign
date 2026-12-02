package dev.waremake.app.node

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.*
import android.system.Os
import android.util.Log
import androidx.room.withTransaction
import dev.waremake.app.App
import dev.waremake.app.Cmd
import dev.waremake.app.Fmt
import dev.waremake.app.data.*
import dev.waremake.app.ui.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Foreground-Service im eigenen Prozess ":node".
 * - startet nodejs-mobile (Baileys) einmal pro Prozess in einem Thread
 * - liest die Ereignisse über den Unix-Socket und schreibt sie in Room
 * - zeigt Benachrichtigungen für neue Nachrichten, wenn die App nicht offen ist
 * - nimmt Befehle der UI per Messenger an (bindService)
 * - Absturz-Bremse, Wecker (Alarm) und Netzwechsel-Erkennung
 */
class NodeService : Service() {
    companion object {
        const val TAG = "WA-KT"
        const val ACTION_RESTART = "dev.waremake.app.RESTART"
        const val ACTION_KEEPALIVE = "dev.waremake.app.KEEPALIVE"
        private const val NOTIF_ID = 1
        private const val KEEPALIVE_MS = 5 * 60_000L
        private const val BRAKE_WINDOW_MS = 10 * 60_000L
        private const val BRAKE_MAX_STARTS = 4

        @Volatile private var nodeStarted = false
        @Volatile var instance: NodeService? = null

        init {
            System.loadLibrary("native-lib")
            System.loadLibrary("node")
        }

        fun start(ctx: Context, action: String? = null) {
            val i = Intent(ctx, NodeService::class.java).setAction(action)
            try { ctx.startForegroundService(i) } catch (e: Exception) { Log.w(TAG, "start fehlgeschlagen: $e") }
        }
    }

    external fun startNodeWithArguments(args: Array<String>): Int

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val events = Channel<String>(Channel.UNLIMITED)
    private lateinit var db: AppDb
    private lateinit var dao: WaDao
    private lateinit var bridge: Bridge
    private lateinit var dataDir: File
    private lateinit var log: KLog

    @Volatile private var uiVisible = false
    @Volatile private var openChat: String? = null
    @Volatile private var state = "idle"
    @Volatile private var stateExtra = ""
    @Volatile private var appTitle = "WA Redesign"   // Customize → App name (kv "appName")
    @Volatile private var braked = false
    private var openSinceJob: Job? = null
    // Doze: ohne wache CPU kann Node den Keepalive (alle 30 s) nicht senden → WhatsApp trennt nach ~60 s (Nachttest 30.11.).
    // Deshalb Partial-WakeLock, solange gekoppelt. Kostet etwas Akku – wird im nächsten Nachttest gemessen.
    private val wakeLock by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "waremake:connection").apply { setReferenceCounted(false) } }
    private fun holdAwake(on: Boolean) {
        if (on && !wakeLock.isHeld) { wakeLock.acquire(); log.i("wakelock an") }
        else if (!on && wakeLock.isHeld) { wakeLock.release(); log.i("wakelock aus") }
    }
    private var avatarJob: Job? = null
    private val notifLines = HashMap<String, ArrayDeque<String>>()
    private var reqSeq = 0

    // Rooms prozessübergreifende Invalidierung kam im Test nicht an → eigener Broadcast an den UI-Prozess (gebündelt)
    private val mainHandler = Handler(Looper.getMainLooper())
    // Gebündelte Änderungsmeldung an die UI. data=false → nur kv (Status/Presence) → UI lädt keine Listen neu.
    @Volatile private var dataDirty = false
    private val changedRunnable = Runnable {
        val d = dataDirty; dataDirty = false
        sendBroadcast(Intent(App.ACTION_DB_CHANGED).setPackage(packageName).putExtra("data", d))
    }
    private fun changed(data: Boolean = true) {
        if (data) dataDirty = true
        mainHandler.removeCallbacks(changedRunnable); mainHandler.postDelayed(changedRunnable, 120)
    }
    private val KV_ONLY = setOf("state", "pair_code", "pair_error", "presence", "pong", "log")

    // ---------------- Lebenszyklus ----------------
    override fun onCreate() {
        super.onCreate()
        instance = this
        db = AppDb.get(this)
        dao = db.dao()
        dataDir = File(filesDir, "wa-data").apply { mkdirs() }
        log = KLog(File(dataDir, "events.log"))
        bridge = Bridge(File(dataDir, "bridge.sock")) { line -> events.trySend(line) }
        scope.launch {
            for (line in events) {
                var t = ""
                try { val o = JSONObject(line); t = o.optString("type"); handle(o) } catch (e: Exception) { Log.e(TAG, "Ereignis-Fehler", e); log.w("ereignis-fehler ${e.message}") }
                changed(data = t !in KV_ONLY)
            }
        }
        registerNetwork()
        log.i("service onCreate pid=${Process.myPid()}")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground(statusText())
        when (intent?.action) {
            ACTION_RESTART -> { log.i("neustart angefordert"); startsFile().delete(); braked = false; if (nodeStarted) bridge.send(JSONObject().put("cmd", "ping")) }
            ACTION_KEEPALIVE -> keepAlive("alarm")
        }
        if (!nodeStarted && !braked) {
            if (brakeTriggered()) {
                braked = true
                log.w("ABSTURZ-BREMSE: zu viele Starts in kurzer Zeit → Node wird nicht gestartet")
                scope.launch { putKv("state", "crashed"); changed() }
                goForeground("Stopped after repeated crashes – open the app to restart")
                return START_NOT_STICKY
            }
            nodeStarted = true
            Thread({ runNode() }, "nodejs").apply { isDaemon = true }.start()
            bridge.start()
        }
        scheduleKeepAlive()
        return if (braked) START_NOT_STICKY else START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder { uiVisible = true; return messenger.binder }
    override fun onRebind(intent: Intent?) { uiVisible = true }
    override fun onUnbind(intent: Intent?): Boolean { uiVisible = false; openChat = null; return true }

    override fun onDestroy() {
        log.i("service onDestroy")
        instance = null
        super.onDestroy()
    }

    // ---------------- Absturz-Bremse ----------------
    private fun startsFile() = File(filesDir, "node-starts.txt")

    /** Merkt sich jeden Node-Start. Mehr als [BRAKE_MAX_STARTS] Starts in 10 min → Bremse. */
    private fun brakeTriggered(): Boolean {
        val now = System.currentTimeMillis()
        val f = startsFile()
        val recent = (if (f.exists()) f.readLines() else emptyList()).mapNotNull { it.trim().toLongOrNull() }.filter { now - it < BRAKE_WINDOW_MS }
        if (recent.size >= BRAKE_MAX_STARTS) return true
        f.writeText((recent + now).joinToString("\n"))
        return false
    }

    // ---------------- Node ----------------
    private fun runNode() {
        val t0 = System.currentTimeMillis()
        val projectDir = File(filesDir, "nodejs-project")
        val stamp = File(filesDir, "nodejs-project.stamp")
        val apkTime = packageManager.getPackageInfo(packageName, 0).lastUpdateTime.toString()
        if (!projectDir.exists() || !stamp.exists() || stamp.readText() != apkTime) {
            projectDir.deleteRecursively()
            unzipAsset("nodejs-project.zip", projectDir)
            stamp.writeText(apkTime)
            log.i("JS-Projekt entpackt in ${System.currentTimeMillis() - t0} ms")
        }
        Os.setenv("TMPDIR", cacheDir.absolutePath, true)
        Os.setenv("HOME", filesDir.absolutePath, true)
        log.i("starte Node")
        val rc = startNodeWithArguments(arrayOf("node", File(projectDir, "boot.mjs").absolutePath, dataDir.absolutePath))
        // Node kann pro Prozess nur einmal laufen → Prozess beenden, START_STICKY startet neu (Bremse zählt mit)
        log.w("Node beendet mit Code $rc → Prozess wird beendet")
        Thread.sleep(500)
        Process.killProcess(Process.myPid())
    }

    private fun unzipAsset(name: String, target: File) {
        ZipInputStream(assets.open(name).buffered()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                val f = File(target, e.name)
                if (!f.canonicalPath.startsWith(target.canonicalPath)) continue
                if (e.isDirectory) f.mkdirs() else {
                    f.parentFile?.mkdirs()
                    f.outputStream().use { zis.copyTo(it) }
                }
            }
        }
    }

    // ---------------- Vordergrund-Benachrichtigung ----------------
    private fun statusText(): String = when (state) {
        "open" -> "Connected"
        "connecting" -> "Connecting …"
        "pairing" -> "Linking …"
        "closed" -> "Disconnected$stateExtra"
        "unpaired", "loggedOut" -> "Not linked"
        "crashed" -> "Stopped after crashes"
        else -> "Starting …"
    }

    private fun goForeground(text: String) {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, App.CH_SERVICE)
            .setContentTitle(appTitle)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING)
            else startForeground(NOTIF_ID, n)
        } catch (e: Exception) { log.w("startForeground fehlgeschlagen: $e") }
    }

    // ---------------- Wecker + Netz ----------------
    private fun scheduleKeepAlive() {
        val am = getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(this, 1, Intent(this, KeepAliveReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + KEEPALIVE_MS, pi)
    }

    fun keepAlive(why: String) {
        log.i("wecker ($why) state=$state")
        bridge.send(JSONObject().put("cmd", "ping"))
        scheduleKeepAlive()
    }

    private fun registerNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java)
        var first = true
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (first) { first = false; return }
                log.i("netz verfügbar → net")
                bridge.send(JSONObject().put("cmd", "net"))
            }
            override fun onLost(network: Network) { log.i("netz weg") }
        })
    }

    // ---------------- Befehle von der UI ----------------
    private val messenger = Messenger(Handler(Looper.getMainLooper()) { msg -> onUiCmd(msg); true })

    private val pendingSends = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val rnd = java.security.SecureRandom()
    private fun nextReq() = "r" + (++reqSeq)

    private fun onUiCmd(msg: Message) {
        val b = msg.data ?: Bundle()
        val what = msg.what
        if (msg.what != Cmd.OPEN_CHAT) Log.i(TAG, "ui-befehl ${msg.what}")
        when (msg.what) {
            Cmd.PAIR -> scope.launch {
                putKv("pairCode", null); putKv("pairError", null)
                bridge.send(JSONObject().put("cmd", "pair").put("phone", b.getString("phone")))
                changed()
            }
            Cmd.SEND_TEXT, Cmd.RESEND -> scope.launch {
                val old = if (what == Cmd.RESEND) dao.message(b.getString("id") ?: return@launch) ?: return@launch else null
                val jid = old?.chatJid ?: b.getString("jid") ?: return@launch
                val text = old?.text ?: b.getString("text") ?: return@launch
                val q = b.getString("quoted")?.let { dao.message(it) }
                // Sofort lokal anzeigen (Uhr = ausstehend), gleiche ID wie bei WhatsApp → keine Dopplung
                val msgId = old?.id ?: ("3EB0" + (1..8).joinToString("") { "%02X".format(rnd.nextInt(256)) })
                if (old == null) {
                    dao.insertMessage(MessageEntity(msgId, jid, true, null, System.currentTimeMillis() / 1000, "text", text, status = 1,
                        quote = q?.let { JSONObject().put("id", it.id).put("sender", it.senderJid ?: JSONObject.NULL).put("fromMe", it.fromMe).put("kind", it.kind).put("text", it.text ?: JSONObject.NULL).toString() }))
                    dao.chat(jid)?.let { c -> dao.upsertChat(c.copy(lastTs = System.currentTimeMillis() / 1000, lastText = text, lastFromMe = true, unread = 0)) }
                } else dao.setStatus(msgId, 1)
                changed()
                val req = nextReq(); pendingSends[req] = msgId
                val o = JSONObject().put("cmd", "send_text").put("reqId", req).put("jid", jid).put("text", text).put("messageId", msgId)
                if (q != null) o.put("quoted", JSONObject().put("id", q.id).put("fromMe", q.fromMe).put("participant", q.senderJid ?: JSONObject.NULL)
                    .put("text", q.text ?: Fmt.preview(q.kind, q.text, q.seconds)))
                bridge.send(o)
            }
            Cmd.SEND_VOICE -> bridge.send(JSONObject().put("cmd", "send_voice").put("reqId", nextReq())
                .put("jid", b.getString("jid")).put("path", b.getString("path")).put("seconds", b.getInt("seconds"))
                .put("waveform", JSONArray((b.getIntArray("waveform") ?: IntArray(0)).toList())))
            Cmd.SEND_STICKER -> scope.launch {
                val jid = b.getString("jid") ?: return@launch; val path = b.getString("path") ?: return@launch
                val msgId = "3EB0" + (1..8).joinToString("") { "%02X".format(rnd.nextInt(256)) }
                dao.insertMessage(MessageEntity(msgId, jid, true, null, System.currentTimeMillis() / 1000, "sticker", null, mediaPath = path, mediaState = 2, status = 1))
                dao.chat(jid)?.let { c -> dao.upsertChat(c.copy(lastTs = System.currentTimeMillis() / 1000, lastText = Fmt.preview("sticker", null, 0), lastFromMe = true, unread = 0)) }
                changed()
                val req = nextReq(); pendingSends[req] = msgId
                bridge.send(JSONObject().put("cmd", "send_sticker").put("reqId", req).put("jid", jid).put("path", path).put("messageId", msgId))
            }
            Cmd.REACT -> scope.launch {
                val id = b.getString("id") ?: return@launch
                val m = dao.message(id) ?: return@launch
                val e = b.getString("emoji") ?: ""
                if (e.isEmpty()) dao.delReaction(id, "me") else dao.putReaction(ReactionEntity(id, "me", e, System.currentTimeMillis()))
                changed()
                bridge.send(JSONObject().put("cmd", "react").put("reqId", nextReq()).put("jid", m.chatJid).put("id", id)
                    .put("fromMe", m.fromMe).put("participant", m.senderJid ?: JSONObject.NULL).put("emoji", e))
            }
            Cmd.DOWNLOAD -> scope.launch {
                val m = dao.message(b.getString("id") ?: return@launch) ?: return@launch
                if (m.raw == null) { dao.setMediaState(m.id, 3); changed(); return@launch }
                dao.setMediaState(m.id, 1); changed()
                bridge.send(JSONObject().put("cmd", "download").put("raw", m.raw))
            }
            Cmd.OPEN_CHAT -> {
                val jid = b.getString("jid")
                openChat = jid
                if (jid != null) {
                    getSystemService(NotificationManager::class.java).cancel(jid.hashCode())
                    synchronized(notifLines) { notifLines.remove(jid) }
                    scope.launch { dao.markRead(jid); changed() }
                }
            }
            Cmd.AVATARS -> bridge.send(JSONObject().put("cmd", "avatars").put("jids", JSONArray((b.getStringArray("jids") ?: emptyArray()).toList())))
            Cmd.PING -> bridge.send(JSONObject().put("cmd", "ping"))
            Cmd.PRESENCE -> bridge.send(JSONObject().put("cmd", "presence").put("jid", b.getString("jid")))
            Cmd.LOGOUT -> { log.w("abmelden angefordert"); bridge.send(JSONObject().put("cmd", "logout").put("reqId", nextReq())) }
        }
    }

    // ---------------- Ereignisse von Node ----------------
    private suspend fun putKv(k: String, v: String?) = dao.putKv(KvEntity(k, v))

    private suspend fun handle(o: JSONObject) {
        when (o.optString("type")) {
            "state" -> onState(o)
            "pair_code" -> { putKv("pairCode", o.getString("code")); putKv("pairError", null) }
            "pair_error" -> { putKv("pairError", o.optString("msg")); putKv("pairCode", null); log.w("kopplung fehlgeschlagen: ${o.optString("msg")}") }
            "lidmap" -> { val a = o.getJSONArray("pairs"); db.withTransaction { for (i in 0 until a.length()) mergeLid(a.getJSONObject(i).getString("lid"), a.getJSONObject(i).getString("pn")) } }
            "contacts" -> { val a = o.getJSONArray("list"); db.withTransaction { for (i in 0 until a.length()) upsertContact(a.getJSONObject(i)) } }
            "chats" -> { val a = o.getJSONArray("list"); db.withTransaction { for (i in 0 until a.length()) upsertChat(a.getJSONObject(i)) } }
            "messages" -> onMessages(o.getJSONArray("list"), o.optBoolean("live"))
            "edit" -> { val id = o.getString("id"); if (o.optBoolean("deleted")) dao.setDeleted(id) else dao.setText(id, o.optStr("text")) }
            "media" -> dao.setMedia(o.getString("id"), o.getString("path"), 2)
            "media_error" -> dao.setMediaState(o.getString("id"), 3)
            "avatar" -> dao.setAvatar(o.getString("jid"), o.optStr("path"), System.currentTimeMillis())
            "groupmeta" -> { val a = o.getJSONArray("list"); db.withTransaction { for (i in 0 until a.length()) a.getJSONObject(i).let {
                putKv("gmeta:" + it.getString("jid"), it.toString()) } } }
            "receipts" -> { val a = o.getJSONArray("list"); val touched = HashSet<String>()
                db.withTransaction { for (i in 0 until a.length()) a.getJSONObject(i).let {
                    val id = it.getString("id"); val u = it.getString("user")
                    val prev = dao.receiptsOf(id).firstOrNull { r -> r.user == u }
                    dao.putReceipt(ReceiptEntity(id, u, maxOf(prev?.delivered ?: 0, it.optLong("delivered"), it.optLong("read")), maxOf(prev?.read ?: 0, it.optLong("read"))))
                    touched += id
                } }
                // Gruppen-Haken: zugestellt/gelesen erst, wenn ALLE (außer mir) es sind
                val me = dao.kv("me")
                for (id in touched) {
                    val m = dao.message(id) ?: continue
                    val n = dao.chat(m.chatJid)?.members?.let { runCatching { JSONArray(it).length() }.getOrNull() } ?: continue
                    val others = (n - 1).coerceAtLeast(1)
                    val rs = dao.receiptsOf(id).filter { it.user != me }
                    when { rs.count { it.read > 0 } >= others -> dao.raiseStatus(id, 4); rs.count { it.delivered > 0 } >= others -> dao.raiseStatus(id, 3) }
                } }
            "status" -> { val a = o.getJSONArray("list"); db.withTransaction { for (i in 0 until a.length()) a.getJSONObject(i).let { dao.raiseStatus(it.getString("id"), it.getInt("status")) } } }
            "reactions" -> { val a = o.getJSONArray("list"); val me = dao.kv("me"); db.withTransaction { for (i in 0 until a.length()) a.getJSONObject(i).let {
                val who = it.getString("sender").let { w -> if (w == "me" || w == me) "me" else w }
                val e = it.optString("emoji")
                if (e.isEmpty()) dao.delReaction(it.getString("id"), who)
                else dao.putReaction(ReactionEntity(it.getString("id"), who, e, it.optLong("ts")))
            } } }
            "presence" -> putKv("presence:" + o.getString("jid"), (o.optStr("state") ?: "") + "|" + o.optLong("lastSeen", 0) + "|" + System.currentTimeMillis())
            "call" -> {
                val id = o.getString("id")
                val old = dao.call(id)
                // „accept“ bleibt stehen; sonst gewinnt der letzte Zustand (offer → timeout/reject/terminate)
                val st = if (old?.status == "accept" && o.getString("status") != "accept") "accept" else o.getString("status")
                dao.upsertCall(CallEntity(id, o.getString("jid"), old?.ts ?: o.optLong("ts"), st, o.optBoolean("video")))
            }
            "stories" -> { val a = o.getJSONArray("list"); db.withTransaction { for (i in 0 until a.length()) a.getJSONObject(i).let {
                dao.insertStory(StoryEntity(it.getString("id"), it.getString("sender"), it.optLong("ts"), it.optString("kind"), it.optStr("text"))) } } }
            "ack" -> if (o.optString("reqId") == "resync") { if (o.optBoolean("ok")) { putKv("appStateResynced2", "1"); log.i("app-state abgeglichen") } else log.w("app-state-abgleich fehlgeschlagen: ${o.optString("msg")}") }
            else if (pendingSends.remove(o.optString("reqId"))?.let { id -> if (!o.optBoolean("ok")) dao.setStatus(id, -1) else dao.raiseStatus(id, 2); true } == true && o.optBoolean("ok")) {}
            else if (!o.optBoolean("ok")) { putKv("lastError", "Sending failed: " + o.optString("msg") + "|" + System.currentTimeMillis()); log.w("befehl fehlgeschlagen: ${o.optString("msg")}") }
        }
    }

    /** Einmalig: Lesestatus alter eigener Nachrichten nachtragen.
     *  1) aus den Rohdaten (status + userReceipt, nur Sprach/Bild/Sticker gespeichert)
     *  2) abgeleitet: Einzelchat, danach kam eine Antwort → gelesen. */
    private suspend fun backfillStatus() {
        val names = mapOf("ERROR" to 0, "PENDING" to 1, "SERVER_ACK" to 2, "DELIVERY_ACK" to 3, "READ" to 4, "PLAYED" to 5)
        var raw = 0; var derived = 0
        db.withTransaction {
            for (m in dao.ownWithRaw()) {
                val j = runCatching { JSONObject(m.raw!!) }.getOrNull() ?: continue
                val st = j.opt("status")?.let { v -> (v as? Number)?.toInt() ?: v.toString().toIntOrNull() ?: names[v.toString()] } ?: 0
                if (st > m.status) { dao.raiseStatus(m.id, st); raw++ }
                j.optJSONArray("userReceipt")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { r ->
                    val u = r.optString("userJid").ifEmpty { null } ?: return@let
                    dao.putReceipt(ReceiptEntity(m.id, u, r.optString("receiptTimestamp").toLongOrNull() ?: 0, r.optString("readTimestamp").toLongOrNull() ?: 0))
                } }
            }
            derived = dao.deriveRead()
        }
        putKv("statusBackfill1", "1"); changed()
        log.i("lesestatus nachgetragen: rohdaten $raw, abgeleitet $derived")
    }

    private suspend fun onState(o: JSONObject) {
        val s = o.getString("state")
        val prev = state
        state = s
        val retry = o.optLong("retryInMs", 0)
        dao.kv("appName")?.let { appTitle = it }
        stateExtra = if (retry > 0) " – retrying in ${retry / 1000} s" else ""
        putKv("state", s)
        putKv("stateCode", if (o.has("code") && !o.isNull("code")) o.get("code").toString() else null)
        putKv("stateMsg", o.optStr("msg"))
        putKv("retryAt", if (retry > 0) (System.currentTimeMillis() + retry).toString() else null)
        putKv("registered", if (o.optBoolean("registered")) "1" else "0")
        o.optJSONObject("me")?.let { putKv("me", it.optString("pn")); it.optStr("name")?.let { n -> putKv("meName", n) } }
        if (s != prev) log.i("status $prev → $s ${o.optString("code")}")
        holdAwake(o.optBoolean("registered") && s in setOf("open", "connecting", "closed"))
        goForeground(statusText())
        if (s == "loggedOut" && prev != "loggedOut") {
            // anderes Konto möglich → lokale Daten weg
            db.clearAllTables()
            putKv("state", s); putKv("registered", "0"); putKv("stateMsg", o.optStr("msg"))
            log.w("abgemeldet → lokale Daten gelöscht")
        }
        if (s == "open") {
            if (dao.kv("statusBackfill1") != "1") scope.launch { backfillStatus() }
            if (dao.kv("appStateResynced2") != "1") scope.launch {
                delay(25_000)   // erst nach dem History-Sync
                if (state == "open") bridge.send(JSONObject().put("cmd", "resync_state").put("reqId", "resync"))
            }
            putKv("pairCode", null); putKv("pairError", null)
            openSinceJob?.cancel()
            // 3 min stabil verbunden → Absturz-Zähler zurücksetzen
            openSinceJob = scope.launch { delay(3 * 60_000); if (state == "open") startsFile().delete() }
            if (avatarJob?.isActive != true) avatarJob = scope.launch {
                delay(30_000)
                while (isActive) {
                    if (state == "open") requestAvatars(dao.chatsNeedingAvatar(System.currentTimeMillis() - 3 * 86_400_000L, 150))
                    delay(6 * 3600_000L)
                }
            }
        }
    }

    private fun requestAvatars(jids: List<String>) {
        if (jids.isEmpty()) return
        bridge.send(JSONObject().put("cmd", "avatars").put("jids", JSONArray(jids)))
    }

    private suspend fun upsertContact(c: JSONObject) {
        val jid = c.getString("jid")
        val old = dao.contact(jid)
        dao.upsertContact(ContactEntity(jid,
            name = c.optStr("name") ?: old?.name,
            notify = c.optStr("notify") ?: old?.notify,
            verified = c.optStr("verified") ?: old?.verified))
    }

    private suspend fun upsertChat(c: JSONObject) {
        val jid = c.getString("jid")
        val old = dao.chat(jid) ?: ChatEntity(jid, isGroup = jid.endsWith("@g.us"))
        dao.upsertChat(old.copy(
            name = c.optStr("name") ?: old.name,
            lastTs = maxOf(old.lastTs, c.optLong("ts", 0)),
            unread = if (c.has("unread")) c.getInt("unread") else old.unread,
            pinned = if (c.has("pinned")) c.getLong("pinned") else old.pinned,
            archived = if (c.has("archived")) c.getBoolean("archived") else old.archived,
            members = c.optJSONArray("members")?.toString() ?: old.members,
        ))
    }

    private suspend fun mergeLid(lid: String, pn: String) {
        if (lid == pn) return
        val lc = dao.chat(lid)
        dao.moveMessages(lid, pn)
        dao.moveSender(lid, pn)
        if (lc != null) {
            val pc = dao.chat(pn)
            val newer = if (pc == null || lc.lastTs > pc.lastTs) lc else pc
            dao.upsertChat(ChatEntity(pn, name = pc?.name ?: lc.name, isGroup = false,
                lastTs = newer.lastTs, lastText = newer.lastText, lastFromMe = newer.lastFromMe,
                unread = (pc?.unread ?: 0) + lc.unread, avatarPath = pc?.avatarPath ?: lc.avatarPath,
                avatarCheckedAt = pc?.avatarCheckedAt ?: 0, pinned = maxOf(pc?.pinned ?: 0, lc.pinned),
                archived = pc?.archived ?: lc.archived))
            dao.deleteChat(lid)
        }
        val lk = dao.contact(lid)
        if (lk != null) {
            val pk = dao.contact(pn)
            dao.upsertContact(ContactEntity(pn, pk?.name ?: lk.name, pk?.notify ?: lk.notify, pk?.verified ?: lk.verified))
            dao.deleteContact(lid)
        }
    }

    private data class Notif(val chat: String, val sender: String?, val line: String, val ts: Long)

    private suspend fun onMessages(a: JSONArray, live: Boolean) {
        val toNotify = ArrayList<Notif>()
        val newChats = ArrayList<String>()
        db.withTransaction {
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val path = o.optStr("path")
                val m = MessageEntity(
                    id = o.getString("id"), chatJid = o.getString("chat"), fromMe = o.optBoolean("fromMe"),
                    senderJid = o.optStr("sender"), ts = o.optLong("ts"), kind = o.optString("kind", "other"),
                    text = o.optStr("text"), seconds = o.optInt("seconds"),
                    mediaPath = path, mediaState = if (path != null) 2 else 0, raw = o.optStr("raw"),
                    status = o.optInt("status", 0), thumb = o.optStr("thumb"), wave = o.optStr("wave"), quote = o.optJSONObject("quote")?.toString(),
                )
                val inserted = dao.insertMessage(m) != -1L
                if (!inserted) { if (path != null) dao.setMedia(m.id, path, 2); if (m.status > 1) dao.raiseStatus(m.id, m.status); continue }
                val old = dao.chat(m.chatJid)
                if (old == null) newChats += m.chatJid
                var c = old ?: ChatEntity(m.chatJid, isGroup = m.chatJid.endsWith("@g.us"))
                if (m.ts >= c.lastTs) c = c.copy(lastTs = m.ts, lastText = Fmt.preview(m.kind, m.text, m.seconds), lastFromMe = m.fromMe)
                if (live && !m.fromMe && m.chatJid != openChat) c = c.copy(unread = c.unread + 1)
                if (live && m.fromMe) c = c.copy(unread = 0)
                dao.upsertChat(c)
                if (live && !m.fromMe) toNotify += Notif(m.chatJid, m.senderJid, Fmt.preview(m.kind, m.text, m.seconds), m.ts)
            }
        }
        if (newChats.isNotEmpty() && state == "open") requestAvatars(newChats.take(50))
        for (n in toNotify) notifyMessage(n)
    }

    private suspend fun displayName(jid: String): String {
        if (jid == dao.kv("me")) return "you"
        val r = dao.chatRow(jid)
        return (r?.chat?.name?.takeIf { it.isNotBlank() } ?: r?.contactName ?: dao.contact(jid)?.let { it.name ?: it.notify ?: it.verified } ?: Fmt.phone(jid)).lowercase()
    }

    private suspend fun notifyMessage(n: Notif) {
        if (n.chat == "0@s.whatsapp.net") return
        if (dao.kv("mute:${n.chat}") == "1") return
        if (uiVisible) { log.i("neue nachricht (app offen, keine benachrichtigung)"); return }
        val title = displayName(n.chat)
        dao.kv("appName")?.let { appTitle = it }
        val line = if (n.chat.endsWith("@g.us") && n.sender != null) displayName(n.sender) + ": " + n.line else n.line
        val lines = synchronized(notifLines) {
            val q = notifLines.getOrPut(n.chat) { ArrayDeque() }
            q.addLast(line); while (q.size > 6) q.removeFirst()
            q.toList()
        }
        val open = Intent(this, MainActivity::class.java).putExtra("chat", n.chat).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(this, n.chat.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val style = Notification.InboxStyle().also { s -> lines.forEach { s.addLine(it) } }
        val notif = Notification.Builder(this, App.CH_MSG)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(line)
            .setSubText(appTitle)
            .setStyle(if (lines.size > 1) style else Notification.BigTextStyle().bigText(line))
            .setNumber(lines.size)
            .setWhen(n.ts * 1000).setShowWhen(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            getSystemService(NotificationManager::class.java).notify(n.chat.hashCode(), notif)
            log.i("benachrichtigung gezeigt")
        } catch (e: SecurityException) { log.w("benachrichtigung verboten: $e") }
    }
}

private fun JSONObject.optStr(k: String): String? = if (has(k) && !isNull(k)) optString(k) else null
