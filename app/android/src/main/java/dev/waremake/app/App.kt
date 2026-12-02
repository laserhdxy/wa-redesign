package dev.waremake.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import dev.waremake.app.data.DbVersion
import java.text.SimpleDateFormat
import java.util.*

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, getString(R.string.ch_service), NotificationManager.IMPORTANCE_LOW).apply {
            description = getString(R.string.ch_service_desc)
            setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_MSG, getString(R.string.ch_messages), NotificationManager.IMPORTANCE_HIGH).apply {
            description = getString(R.string.ch_messages_desc)
        })
        // Nur im UI-Prozess: Änderungen aus dem :node-Prozess an die Room-Beobachter weitergeben
        if (!getProcessName().contains(':')) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    if (i.getBooleanExtra("data", true)) DbVersion.v.value++ else DbVersion.kv.value++
                }
            }
            val f = IntentFilter(ACTION_DB_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(r, f)
        }
    }

    companion object {
        const val ACTION_DB_CHANGED = "dev.waremake.app.DB_CHANGED"
        const val CH_SERVICE = "service"
        const val CH_MSG = "messages"
    }
}

/** Befehle UI → NodeService (Messenger, prozessübergreifend). */
object Cmd {
    const val PAIR = 1
    const val SEND_TEXT = 2
    const val SEND_VOICE = 3
    const val DOWNLOAD = 4
    const val OPEN_CHAT = 5
    const val AVATARS = 6
    const val PING = 7
    const val PRESENCE = 8
    const val LOGOUT = 9
    const val REACT = 10
    const val RESEND = 11
    const val SEND_STICKER = 12
}

object Fmt {
    fun phone(jid: String): String {
        val user = jid.substringBefore('@')
        return if (jid.endsWith("@s.whatsapp.net")) "+$user" else user
    }

    fun time(tsSec: Long): String {
        if (tsSec <= 0) return ""
        val d = Date(tsSec * 1000)
        val now = Calendar.getInstance()
        val c = Calendar.getInstance().apply { time = d }
        val sameDay = now.get(Calendar.YEAR) == c.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)
        if (sameDay) return SimpleDateFormat("h:mm a", Locale.US).format(d)
        now.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = now.get(Calendar.YEAR) == c.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)
        if (yesterday) return "Yesterday"
        return SimpleDateFormat("MM/dd/yy", Locale.US).format(d)
    }

    fun clock(tsSec: Long): String = SimpleDateFormat("h:mm a", Locale.US).format(Date(tsSec * 1000))
    fun day(tsSec: Long): String = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.US).format(Date(tsSec * 1000))

    fun dur(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)

    /** Kurzer Text für Chatliste und Benachrichtigung. */
    fun preview(kind: String, text: String?, seconds: Int): String = when (kind) {
        "text" -> text ?: ""
        "ptt" -> "🎤 Voice message (${dur(seconds)})"
        "audio" -> "🎵 Audio (${dur(seconds)})"
        "image" -> "📷 Photo" + (text?.let { " · $it" } ?: "")
        "video" -> "🎥 Video" + (text?.let { " · $it" } ?: "")
        "gif" -> "GIF"
        "document" -> "📄 " + (text ?: "Document")
        "sticker" -> "Sticker"
        "contact" -> "👤 " + (text ?: "Contact")
        "location" -> "📍 " + (text ?: "Location")
        "poll" -> "📊 " + (text ?: "Poll")
        "deleted" -> "🚫 Message deleted"
        else -> "[" + (text ?: kind) + "]"
    }
}
