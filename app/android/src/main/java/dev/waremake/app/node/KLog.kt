package dev.waremake.app.node

import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/** Schreibt Kotlin-Ereignisse in logcat und in dieselbe events.log wie Node (zur Auswertung nach dem Test). */
class KLog(private val file: File) {
    private val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    fun i(msg: String) { Log.i(NodeService.TAG, msg); write("KT $msg") }
    fun w(msg: String) { Log.w(NodeService.TAG, msg); write("KT ! $msg") }
    @Synchronized private fun write(line: String) {
        try { file.appendText(fmt.format(Date()) + " " + line + "\n") } catch (_: Exception) {}
    }
}
