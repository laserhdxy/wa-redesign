package dev.waremake.app.ui

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.waremake.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app updater: asks the GitHub Releases API for the latest release, compares the version,
 * downloads the .apk asset and hands it to PackageInstaller. Android always shows its own
 * confirmation dialog – nothing is installed without the user tapping "Update".
 */
object Updater {
    // Public repository (releases tagged alpha2.3, alpha2.4 … with asset wa-redesign-<version>.apk). Compared numerically: alpha2.10 > alpha2.3.
    const val OWNER = "laserhdxy"
    const val REPO = "whatsapp-redesign"
    private const val DAY_MS = 24 * 3600_000L

    data class Release(val tag: String, val name: String, val body: String, val apkUrl: String, val size: Long)

    sealed class State {
        object Idle : State()
        object Checking : State()
        data class Available(val r: Release) : State()
        data class Downloading(val r: Release, val progress: Float) : State()
        data class Failed(val msg: String) : State()
    }

    val state = MutableStateFlow<State>(State.Idle)
    val configured get() = OWNER != "OWNER" && REPO != "REPO"

    /** "alpha2.3" → [2, 3]; "v1.10.2" → [1, 10, 2]. Prerelease word is ignored, numbers decide. */
    fun parts(v: String): List<Int> = Regex("\\d+").findAll(v).map { it.value.toIntOrNull() ?: 0 }.toList()
    fun isNewer(remote: String, local: String = BuildConfig.VERSION_NAME): Boolean {
        val a = parts(remote); val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) { val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }; if (x != y) return x > y }
        return false
    }

    private fun fetchLatest(): Release? {
        val c = URL("https://api.github.com/repos/$OWNER/$REPO/releases/latest").openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "wa-redesign-updater")
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        try {
            if (c.responseCode == 404) return null
            if (c.responseCode != 200) error("GitHub answered ${c.responseCode}")
            val o = JSONObject(c.inputStream.bufferedReader().readText())
            val assets = o.optJSONArray("assets")
            var url: String? = null; var size = 0L
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").let { it.endsWith(".apk", true) && (url == null || it.startsWith("wa-redesign")) }) { url = a.optString("browser_download_url"); size = a.optLong("size") }
            }
            val tag = o.optString("tag_name")
            return Release(tag, o.optString("name").ifBlank { tag }, o.optString("body"), url ?: return null, size)
        } finally { c.disconnect() }
    }

    /** manual = from Settings (shows toasts); otherwise silent and at most once per day. */
    suspend fun check(ctx: Context, manual: Boolean) {
        if (!configured) { if (manual) toast(ctx, "Update source not configured yet"); return }
        val now = System.currentTimeMillis()
        if (!manual && now - Prefs.lastUpdateCheck.value < DAY_MS) return
        if (state.value is State.Checking || state.value is State.Downloading) return
        state.value = State.Checking
        val r = withContext(Dispatchers.IO) { runCatching { fetchLatest() } }
        Prefs.setLastUpdateCheck(now)
        r.onFailure { state.value = if (manual) State.Failed(it.message ?: "Network error") else State.Idle }
        r.onSuccess { rel ->
            state.value = when {
                rel != null && isNewer(rel.tag) && (manual || rel.tag != Prefs.skippedUpdate.value) -> State.Available(rel)
                else -> { if (manual) toast(ctx, "You're up to date (${BuildConfig.VERSION_NAME})"); State.Idle }
            }
        }
    }

    suspend fun downloadAndInstall(ctx: Context, r: Release) {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            toast(ctx, "Allow installing updates from this app, then tap Update again")
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        state.value = State.Downloading(r, 0f)
        val res = withContext(Dispatchers.IO) {
            runCatching {
                val f = File(ctx.cacheDir, "update.apk")
                val c = URL(r.apkUrl).openConnection() as HttpURLConnection
                c.setRequestProperty("User-Agent", "wa-redesign-updater"); c.connectTimeout = 15_000; c.readTimeout = 30_000
                val total = c.contentLengthLong.takeIf { it > 0 } ?: r.size
                c.inputStream.use { inp -> f.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024); var done = 0L
                    while (true) { val n = inp.read(buf); if (n < 0) break; out.write(buf, 0, n); done += n
                        if (total > 0) state.value = State.Downloading(r, done.toFloat() / total) }
                } }
                c.disconnect()
                val pi = ctx.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(ctx.packageName) }
                val id = pi.createSession(params)
                pi.openSession(id).use { s ->
                    f.inputStream().use { inp -> s.openWrite("base.apk", 0, f.length()).use { out -> inp.copyTo(out); s.fsync(out) } }
                    val cb = PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateReceiver::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                    s.commit(cb.intentSender)
                }
            }
        }
        state.value = res.fold({ State.Idle }, { State.Failed(it.message ?: "Download failed") })
    }

    fun toast(ctx: Context, s: String) = android.os.Handler(android.os.Looper.getMainLooper()).post { Toast.makeText(ctx, s, Toast.LENGTH_LONG).show() }
}

/** PackageInstaller result: shows the system confirmation dialog (user must confirm). */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> Updater.toast(ctx, "Update not installed: " + (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "cancelled"))
        }
    }
}

/** Dialog for an available update (changelog = release body). Shown from anywhere in the main UI. */
@Composable
fun UpdateDialog() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by Updater.state.collectAsState()
    val r = when (val s = st) { is Updater.State.Available -> s.r; is Updater.State.Downloading -> s.r; else -> null }
    val failed = st as? Updater.State.Failed
    GlassDialog(r != null || failed != null, onDismiss = { if (st !is Updater.State.Downloading) Updater.state.value = Updater.State.Idle }) {
        if (failed != null) {
            Text("Update check failed", style = T.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp), modifier = Modifier.padding(10.dp))
            Text(failed.msg, style = T.body.copy(fontSize = 14.sp), color = C.fg2, modifier = Modifier.padding(horizontal = 10.dp))
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) { DialogBtn("OK", true) { Updater.state.value = Updater.State.Idle } }
            return@GlassDialog
        }
        val rel = r ?: return@GlassDialog
        Text("Update available", style = T.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp), modifier = Modifier.padding(start = 10.dp, top = 10.dp, end = 10.dp))
        Text("${BuildConfig.VERSION_NAME} → ${rel.tag}" + if (rel.size > 0) " · ${rel.size / 1_000_000} MB" else "", style = T.meta, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
        Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(rel.body.ifBlank { "No changelog." }, style = T.body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = C.fg2)
        }
        val dl = st as? Updater.State.Downloading
        if (dl != null) {
            LinearProgressIndicator({ dl.progress }, Modifier.fillMaxWidth().padding(10.dp), color = LocalAccent.current)
            Text("Downloading … ${(dl.progress * 100).toInt()} %", style = T.meta, modifier = Modifier.padding(horizontal = 10.dp))
        } else Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) {
            DialogBtn("Skip", false) { Prefs.setSkippedUpdate(rel.tag); Updater.state.value = Updater.State.Idle }
            DialogBtn("Later", false) { Updater.state.value = Updater.State.Idle }
            DialogBtn("Update", true) { scope.launch { Updater.downloadAndInstall(ctx, rel) } }
        }
    }
}
