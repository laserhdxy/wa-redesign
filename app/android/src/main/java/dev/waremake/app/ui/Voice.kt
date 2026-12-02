package dev.waremake.app.ui

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Sprachnachricht aufnehmen: Opus in OGG, mono, 48 kHz, 32 kbit/s. Waveform aus getMaxAmplitude (alle 100 ms). */
class VoiceRecorder(private val ctx: Context) {
    class Result(val file: File, val seconds: Int, val waveform: IntArray)

    private var rec: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L
    private val amps = ArrayList<Int>()
    private var job: Job? = null

    fun start(scope: CoroutineScope): Boolean {
        cancel()
        val dir = File(ctx.filesDir, "wa-data/outbox").apply { mkdirs() }
        val f = File(dir, "rec-${System.currentTimeMillis()}.ogg")
        return try {
            @Suppress("DEPRECATION")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.OGG)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(48000)
            r.setAudioEncodingBitRate(32000)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            rec = r; file = f; startedAt = System.currentTimeMillis(); amps.clear()
            job = scope.launch { while (isActive) { runCatching { amps += r.maxAmplitude }; delay(100) } }
            true
        } catch (e: Exception) {
            Log.w("WA-UI", "Aufnahme-Start fehlgeschlagen", e); cancel(); false
        }
    }

    /** Stoppt; null wenn zu kurz (< 0,8 s) oder fehlgeschlagen. */
    fun stop(): Result? {
        job?.cancel()
        val r = rec ?: return null
        val f = file ?: return null
        val ms = System.currentTimeMillis() - startedAt
        rec = null
        val ok = try { r.stop(); true } catch (e: Exception) { false }
        r.release()
        if (!ok || ms < 800 || f.length() == 0L) { f.delete(); return null }
        return Result(f, (ms / 1000.0).roundToInt().coerceAtLeast(1), waveform())
    }

    fun cancel() {
        job?.cancel()
        rec?.let { runCatching { it.stop() }; it.release() }
        rec = null
        file?.takeIf { it.exists() && startedAt > 0 }?.let { if (it.length() == 0L) it.delete() }
    }

    private fun waveform(): IntArray {
        val n = 64
        if (amps.isEmpty()) return IntArray(n)
        val v = DoubleArray(n) { i -> sqrt(amps[(i * amps.size / n).coerceAtMost(amps.size - 1)].toDouble()) }
        val max = v.maxOrNull()?.takeIf { it > 0 } ?: 1.0
        return IntArray(n) { (100 * v[it] / max).roundToInt().coerceIn(0, 100) }
    }
}

/** Ein Player für den ganzen Chat: Play/Pause, Position. */
class VoicePlayer {
    private var mp: MediaPlayer? = null
    var playingId by mutableStateOf<String?>(null); private set
    var paused by mutableStateOf(false); private set
    var posMs by mutableIntStateOf(0); private set
    private var ticker: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    fun toggle(id: String, path: String): Boolean {
        val cur = mp
        if (playingId == id && cur != null) {
            if (cur.isPlaying) { cur.pause(); paused = true } else { cur.start(); paused = false }
            return true
        }
        release()
        return try {
            val p = MediaPlayer()
            p.setDataSource(path)
            p.setOnCompletionListener { release() }
            p.prepare()
            runCatching { p.playbackParams = p.playbackParams.setSpeed(speed) }
            p.start()
            mp = p; playingId = id; paused = false
            ticker = scope.launch { while (isActive) { mp?.let { posMs = it.currentPosition }; delay(200) } }
            true
        } catch (e: Exception) {
            Log.w("WA-UI", "Abspielen fehlgeschlagen", e); release(); false
        }
    }

    var speed by mutableFloatStateOf(1f)
    fun changeSpeed(v: Float) {
        speed = v
        mp?.let { runCatching { val was = it.isPlaying; it.playbackParams = it.playbackParams.setSpeed(v); if (!was) it.pause() } }
    }

    fun release() {
        ticker?.cancel(); ticker = null
        mp?.let { runCatching { it.stop() }; it.release() }
        mp = null; playingId = null; paused = false; posMs = 0
    }
}
