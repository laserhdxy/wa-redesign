package dev.waremake.app.node

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager

/** Wecker alle ~5 min (auch im Doze): kurz wach halten, Node anpingen (toten Socket erkennen / Reconnect vorziehen). */
class KeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val wl = ctx.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "waremake:keepalive")
        wl.acquire(20_000)
        val svc = NodeService.instance
        if (svc != null) svc.keepAlive("alarm") else NodeService.start(ctx, NodeService.ACTION_KEEPALIVE)
    }
}

/** Nach Neustart des Handys / App-Update die Verbindung wieder aufbauen. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        // Nach einem App-Update zählen die vorherigen Starts nicht für die Absturz-Bremse
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) java.io.File(ctx.filesDir, "node-starts.txt").delete()
        NodeService.start(ctx)
    }
}

/** Nur per ADB (Recht DUMP hat nur die Shell): events.log + DB-Schnappschuss nach
 *  /sdcard/Android/data/dev.waremake.app/files/export/ kopieren. Ersatz für `run-as`, seit die APK nicht mehr debuggable ist.
 *  adb shell am broadcast -a dev.waremake.app.EXPORT -n dev.waremake.app/.node.ExportReceiver */
class ExportReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pr = goAsync()
        Thread {
            try {
                val out = java.io.File(ctx.getExternalFilesDir(null), "export").apply { mkdirs() }
                java.io.File(ctx.filesDir, "wa-data/events.log").takeIf { it.exists() }?.copyTo(java.io.File(out, "events.log"), overwrite = true)
                dev.waremake.app.data.DbBackup.snapshot(ctx, java.io.File(out, "wa.db"))
            } catch (e: Exception) { android.util.Log.w("WA-EXPORT", "export fehlgeschlagen", e) } finally { pr.finish() }
        }.start()
    }
}
