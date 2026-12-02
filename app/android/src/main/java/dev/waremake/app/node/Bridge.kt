package dev.waremake.app.node

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue

/**
 * Client für den Unix-Socket von Node (gleicher Prozess, privater App-Ordner).
 * Verbindet sich immer wieder neu; ausgehende Befehle werden gepuffert, bis die Verbindung steht.
 */
class Bridge(private val sockFile: File, private val onLine: (String) -> Unit) {
    private val outQueue = LinkedBlockingQueue<Pair<Long, String>>()
    @Volatile private var out: OutputStream? = null
    @Volatile private var started = false

    fun start() {
        if (started) return
        started = true
        Thread({ readLoop() }, "bridge-read").apply { isDaemon = true }.start()
        Thread({ writeLoop() }, "bridge-write").apply { isDaemon = true }.start()
    }

    /** Befehle, die länger als 60 s auf die Verbindung warten mussten, werden verworfen (z. B. Senden während der Absturz-Bremse). */
    fun send(o: JSONObject) { outQueue.put(System.currentTimeMillis() to o.toString()) }

    private fun readLoop() {
        while (true) {
            try {
                if (!sockFile.exists()) { Thread.sleep(300); continue }
                val s = LocalSocket()
                s.connect(LocalSocketAddress(sockFile.absolutePath, LocalSocketAddress.Namespace.FILESYSTEM))
                Log.i(NodeService.TAG, "bridge verbunden")
                out = s.outputStream
                s.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach(onLine) }
                Log.w(NodeService.TAG, "bridge: Verbindung zu")
            } catch (e: Exception) {
                Log.w(NodeService.TAG, "bridge: ${e.message}")
            }
            out = null
            Thread.sleep(500)
        }
    }

    private fun writeLoop() {
        while (true) {
            val (at, line) = outQueue.take()
            while (true) {
                if (System.currentTimeMillis() - at > 60_000) { Log.w(NodeService.TAG, "bridge: alter Befehl verworfen"); break }
                val o = out
                if (o != null) {
                    try { o.write((line + "\n").toByteArray(Charsets.UTF_8)); o.flush(); break }
                    catch (e: Exception) { Log.w(NodeService.TAG, "bridge write: ${e.message}"); out = null }
                }
                Thread.sleep(300)
            }
        }
    }
}
