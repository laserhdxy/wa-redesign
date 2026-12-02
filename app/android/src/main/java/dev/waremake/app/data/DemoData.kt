package dev.waremake.app.data

import android.content.Context
import android.graphics.*
import android.util.Base64
import java.io.File
import kotlin.random.Random

/**
 * Demo mode content for screenshots: invented people, groups, voice messages, stickers, reactions and enough
 * history for the statistics. Lives only in demo.db + files/demo/. Numbers are from the fictional 555-01xx range.
 * All avatars/photos/stickers are generated graphics (gradients, initials, simple shapes) – no real photos.
 */
object DemoData {
    private const val SEEDED = "demoSeeded2"
    private fun j(n: Int) = "1555010%02d@s.whatsapp.net".format(n)
    private fun g(n: Int) = "demo-group-$n@g.us"
    val ME = j(0)

    private data class P(val n: Int, val name: String, val hue: Float)
    private val people = listOf(
        P(1, "Maya Chen", 160f), P(2, "Jonas Berg", 210f), P(3, "Priya Patel", 330f), P(4, "Sam Rivera", 30f),
        P(5, "Leo Martin", 265f), P(6, "Grandma Rose", 350f), P(7, "Noah Kim", 190f), P(8, "Emma Fischer", 45f),
        P(9, "Kai Nakamura", 120f), P(10, "Lina Okafor", 290f), P(11, "Theo Laurent", 240f), P(12, "Ava Brooks", 10f),
    )
    private fun pj(i: Int) = j(people[i - 1].n)

    suspend fun ensure(ctx: Context, dao: WaDao) {
        if (dao.kv(SEEDED) == null) seed(ctx, dao)
        // fresh "online" for the screenshot chat each time demo mode opens
        dao.putKv(KvEntity("presence:${pj(1)}", "available|0|${System.currentTimeMillis()}"))
    }

    private suspend fun seed(ctx: Context, dao: WaDao) {
        val dir = File(ctx.filesDir, "demo").apply { mkdirs() }
        val rnd = Random(42)
        val now = System.currentTimeMillis() / 1000
        var id = 0
        fun nid() = "DEMO%05d".format(++id)
        val all = ArrayList<MessageEntity>()
        fun wave(): String = Base64.encodeToString(ByteArray(64) { (20 + rnd.nextInt(80)).toByte() }, Base64.NO_WRAP)

        dao.putKv(KvEntity("registered", "1")); dao.putKv(KvEntity("me", ME)); dao.putKv(KvEntity("meName", "Alex"))
        dao.putKv(KvEntity("state", "open"))

        people.forEach { p ->
            dao.upsertContact(ContactEntity(j(p.n), p.name))
            dao.upsertChat(ChatEntity(j(p.n), p.name, avatarPath = avatar(dir, "p${p.n}", p.name, p.hue)))
        }
        dao.upsertChat(ChatEntity(ME, "Alex", avatarPath = avatar(dir, "me", "Alex", 200f)))

        data class G(val n: Int, val name: String, val hue: Float, val members: List<Int>, val desc: String)
        val groups = listOf(
            G(1, "Weekend Hikers", 140f, listOf(1, 2, 4, 9, 10), "Trails, snacks and questionable shortcuts. Meet-up every second Saturday."),
            G(2, "Book Club", 25f, listOf(3, 5, 8, 11, 12), "One book a month. Spoilers only after the meeting!"),
            G(3, "Flat 4B", 200f, listOf(2, 7), "Rent, groceries, plants."),
            G(4, "Design Crew", 280f, listOf(1, 3, 5, 7, 9, 11, 12), "Sharing work in progress and good fonts."),
        )
        groups.forEach { gr ->
            val mem = (gr.members.map { pj(it) } + ME)
            dao.upsertChat(ChatEntity(g(gr.n), gr.name, isGroup = true, avatarPath = avatar(dir, "g${gr.n}", gr.name, gr.hue),
                members = org.json.JSONArray(mem).toString()))
            dao.putKv(KvEntity("gmeta:${g(gr.n)}", org.json.JSONObject().put("desc", gr.desc)
                .put("admins", org.json.JSONArray(listOf(ME, mem.first()))).put("created", now - 400L * 86400).toString()))
        }

        // ---------- filler history (for statistics) ----------
        val filler = listOf("Sounds good!", "Haha yes", "On my way", "Did you see that?", "Thanks a lot 🙏", "See you tomorrow",
            "Can't wait!", "Good morning ☀️", "How was your day?", "Love it", "Let me check", "Sure, no problem", "That's hilarious 😂",
            "Almost there", "Coffee later?", "Perfect", "I'll bring snacks", "Miss you!", "Sent you the link", "Nice one 👏")
        val weights = intArrayOf(0, 0, 0, 0, 0, 0, 1, 3, 5, 4, 3, 3, 5, 4, 3, 3, 3, 4, 6, 8, 9, 8, 6, 2)
        fun hour(): Int { val t = rnd.nextInt(weights.sum()); var a = 0; for (h in 0..23) { a += weights[h]; if (t < a) return h }; return 20 }
        val chatsForFiller = people.take(10).map { j(it.n) } + groups.map { g(it.n) }
        for (c in chatsForFiller) {
            val heavy = c == pj(1) || c == pj(2) || c == g(1)
            repeat(if (heavy) 90 else 25 + rnd.nextInt(25)) {
                val day = 3 + rnd.nextInt(80)
                val ts = (now / 86400 - day) * 86400 + hour() * 3600 + rnd.nextInt(3600)
                val mine = rnd.nextFloat() < 0.45f
                val sender = if (mine) null else if (c.endsWith("@g.us")) groups.first { g(it.n) == c }.members.random(rnd).let { pj(it) } else c
                val voice = rnd.nextFloat() < 0.08f
                all += MessageEntity(nid(), c, mine, sender, ts, if (voice) "ptt" else "text", if (voice) null else filler.random(rnd),
                    seconds = if (voice) 5 + rnd.nextInt(60) else 0, status = if (mine) 4 else 0, wave = if (voice) wave() else null)
            }
        }

        // ---------- scripted recent conversations ----------
        class S(val chat: String, val minsAgo: Int, val from: String?, val kind: String = "text", val text: String? = null, val secs: Int = 0,
                val media: String? = null, val status: Int = 4, val reacts: List<Pair<String, String>> = emptyList(), val saved: Boolean = false)
        fun me(c: String, m: Int, t: String, st: Int = 4, r: List<Pair<String, String>> = emptyList()) = S(c, m, null, text = t, status = st, reacts = r)
        val photoTrail = photo(dir, "trail", 150f, true); val photoLake = photo(dir, "lake", 200f, false)
        val photoSunset = photo(dir, "sunset", 20f, true); val photoDesk = photo(dir, "desk", 270f, false)
        val stWave = sticker(dir, "wave", "👋", 45f); val stParty = sticker(dir, "party", "🥳", 300f); val stCoffee = sticker(dir, "coffee", "☕", 25f)
        val stHeart = sticker(dir, "heart", "💖", 330f)
        val m1 = pj(1); val m2 = pj(2); val m3 = pj(3); val m4 = pj(4); val m6 = pj(6); val m9 = pj(9); val m10 = pj(10)
        val script = listOf(
            // Maya – the hero chat
            S(m1, 190, m1, text = "Morning! Are we still on for Saturday? 🥾"),
            me(m1, 186, "Absolutely! Which trail are you thinking?"),
            S(m1, 180, m1, "image", "The ridge loop – look at this view from last time", media = photoTrail, reacts = listOf("me" to "😍")),
            me(m1, 175, "Okay that's unreal. I'm in!", r = listOf(m1 to "❤️")),
            S(m1, 120, m1, "ptt", secs = 23),
            me(m1, 95, "Haha deal, I'll bring the good sandwiches"),
            S(m1, 40, m1, text = "Perfect. Let's meet at the parking lot at 8? ☕ on me", saved = true),
            S(m1, 38, m1, "sticker", media = stCoffee),
            me(m1, 6, "8 works. See you there!", st = 3),
            // Jonas
            S(m2, 300, m2, text = "Did you water the plants? 🌱"),
            me(m2, 290, "Yes! The big one even has a new leaf"),
            S(m2, 288, m2, "sticker", media = stParty, reacts = listOf("me" to "😂")),
            S(m2, 70, m2, text = "Pizza tonight?"),
            me(m2, 65, "Always 🍕"),
            // Priya (unread)
            S(m3, 30, m3, text = "Finished the book in one night 📚"),
            S(m3, 29, m3, text = "No spoilers but the ending!!"),
            // Sam
            S(m4, 600, m4, "sticker", media = stWave),
            me(m4, 590, "Hey Sam! Long time"),
            S(m4, 580, m4, "ptt", secs = 41),
            // Grandma
            S(m6, 1500, m6, text = "Thank you for the flowers, sweetheart 💐"),
            me(m6, 1490, "You're welcome! Call you on Sunday ❤️", r = listOf(m6 to "❤️")),
            S(m6, 1480, m6, "sticker", media = stHeart),
            // Weekend Hikers group
            S(g(1), 240, m9, text = "Weather looks great for Saturday ☀️"),
            S(g(1), 236, m10, "image", "Last trip, for motivation", media = photoLake, reacts = listOf(m1 to "🔥", m2 to "🔥", "me" to "😍")),
            S(g(1), 230, m1, text = "Who's driving? I have space for 3"),
            me(g(1), 226, "Count me in! 🙋", r = listOf(m1 to "👍")),
            S(g(1), 200, m2, "ptt", secs = 17),
            S(g(1), 150, m4, text = "Bringing my new camera 📷"),
            S(g(1), 12, m10, text = "See you all at 8!"),
            // Book Club
            S(g(2), 500, pj(5), text = "Next pick: something short please 😅"),
            S(g(2), 480, pj(8), text = "I vote for the sci-fi one"),
            me(g(2), 470, "Seconded!", r = listOf(pj(8) to "🙌")),
            S(g(2), 90, pj(12), "sticker", media = stParty),
            // Flat 4B
            S(g(3), 900, pj(7), text = "Who ate my yogurt 👀"),
            me(g(3), 890, "Not me! Maybe the cat 🐈"),
            S(g(3), 880, m2, text = "We don't have a cat"),
            // Design Crew
            S(g(4), 360, pj(11), "image", "New poster draft – thoughts?", media = photoSunset, reacts = listOf("me" to "👏", m3 to "😍")),
            me(g(4), 350, "Love the colors. Maybe a bit more space at the top?"),
            S(g(4), 340, pj(11), text = "Good call, updating now"),
            S(g(4), 60, m3, "image", "My desk today", media = photoDesk),
        )
        val savedIds = ArrayList<String>()
        for (s in script) {
            val mid = nid()
            val sender = s.from
            all += MessageEntity(mid, s.chat, s.from == null, sender, now - s.minsAgo * 60L, s.kind, s.text, seconds = s.secs,
                mediaPath = s.media, mediaState = if (s.media != null) 2 else 0, status = if (s.from == null) s.status else 0,
                wave = if (s.kind == "ptt") wave() else null)
            s.reacts.forEachIndexed { i, (who, e) -> dao.putReaction(ReactionEntity(mid, who, e, (now - s.minsAgo * 60L + 30 + i) * 1000)) }
            if (s.saved) savedIds += mid
        }
        all.forEach { dao.insertMessage(it) }
        savedIds.forEach { dao.save(SavedEntity(it, System.currentTimeMillis())) }

        // chat list fields from the latest message
        val unread = mapOf(m3 to 2, g(1) to 3, g(4) to 1)
        val pinned = mapOf(m1 to now, m2 to now - 1, g(1) to now - 2)
        for (c in chatsForFiller + listOf(pj(11), pj(12))) {
            val last = all.filter { it.chatJid == c }.maxByOrNull { it.ts } ?: continue
            val old = dao.chat(c) ?: continue
            dao.upsertChat(old.copy(lastTs = last.ts, lastText = dev.waremake.app.Fmt.preview(last.kind, last.text, last.seconds),
                lastFromMe = last.fromMe, unread = unread[c] ?: 0, pinned = pinned[c] ?: 0))
        }

        // calls, status updates, a folder
        listOf(Triple(m1, 50, "accept"), Triple(m6, 300, "accept"), Triple(m4, 1300, "reject"), Triple(m2, 2900, "accept"),
            Triple(pj(7), 4400, "timeout"), Triple(m3, 7000, "accept")).forEachIndexed { i, (who, mins, st) ->
            dao.upsertCall(CallEntity("DEMOCALL$i", who, now - mins * 60L, st, i % 3 == 1))
        }
        listOf(Triple(m10, 35, "Golden hour at the lake 🌅"), Triple(m9, 80, "New trail shoes!"), Triple(pj(8), 200, "Reading corner ☕📖"),
            Triple(pj(5), 500, "Sunday pancakes")).forEachIndexed { i, (who, mins, t) ->
            dao.insertStory(StoryEntity("DEMOSTORY$i", who, now - mins * 60L, "text", t, seen = i >= 2))
        }
        val fid = dao.addFolder(FolderEntity(name = "Outdoors", ord = 0))
        dao.putFolderChat(FolderChatEntity(fid, m1)); dao.putFolderChat(FolderChatEntity(fid, g(1))); dao.putFolderChat(FolderChatEntity(fid, m9))
        dao.putKv(KvEntity(SEEDED, "1"))
    }

    // ---------------- generated graphics ----------------
    private fun hsv(h: Float, s: Float, v: Float, a: Int = 255) = Color.HSVToColor(a, floatArrayOf(((h % 360) + 360) % 360, s, v))
    private fun save(dir: File, name: String, b: Bitmap): String {
        val f = File(dir, "$name.png"); f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; b.recycle(); return f.path
    }

    /** Gradient + initials. */
    private fun avatar(dir: File, key: String, name: String, hue: Float): String {
        val s = 192; val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, s.toFloat(), s.toFloat(), hsv(hue, .55f, .85f), hsv(hue + 40, .75f, .45f), Shader.TileMode.CLAMP) })
        c.drawCircle(s * .8f, s * .2f, s * .35f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(40, 255, 255, 255) })
        val ini = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = s * .38f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER }
        c.drawText(ini, s / 2f, s / 2f - (p.descent() + p.ascent()) / 2, p)
        return save(dir, "av-$key", b)
    }

    /** Simple landscape: sky gradient, sun, two mountain layers (or water). */
    private fun photo(dir: File, key: String, hue: Float, mountains: Boolean): String {
        val w = 800; val h = 600; val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), hsv(hue, .45f, .95f), hsv(hue + 30, .35f, .55f), Shader.TileMode.CLAMP) })
        c.drawCircle(w * .7f, h * .32f, 70f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hsv(45f, .35f, 1f, 230) })
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (mountains) {
            p.color = hsv(hue + 180, .35f, .45f)
            c.drawPath(Path().apply { moveTo(0f, h * .75f); lineTo(w * .25f, h * .42f); lineTo(w * .45f, h * .65f); lineTo(w * .7f, h * .38f); lineTo(w.toFloat(), h * .7f); lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close() }, p)
            p.color = hsv(hue + 190, .45f, .28f)
            c.drawPath(Path().apply { moveTo(0f, h * .9f); lineTo(w * .35f, h * .62f); lineTo(w * .6f, h * .85f); lineTo(w * .85f, h * .66f); lineTo(w.toFloat(), h * .8f); lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close() }, p)
        } else {
            p.shader = LinearGradient(0f, h * .6f, 0f, h.toFloat(), hsv(hue + 10, .55f, .6f), hsv(hue + 20, .6f, .3f), Shader.TileMode.CLAMP)
            c.drawRect(0f, h * .6f, w.toFloat(), h.toFloat(), p)
            p.shader = null; p.color = Color.argb(70, 255, 255, 255)
            for (i in 0 until 6) c.drawRect(w * .55f, h * (.63f + i * .05f), w * (.85f - i * .03f), h * (.635f + i * .05f), p)
        }
        return save(dir, "ph-$key", b)
    }

    /** Big emoji on a soft blob, transparent background. */
    private fun sticker(dir: File, key: String, emoji: String, hue: Float): String {
        val s = 320; val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawCircle(s / 2f, s / 2f, s * .44f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hsv(hue, .35f, 1f, 200) })
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = s * .5f; textAlign = Paint.Align.CENTER }
        c.drawText(emoji, s / 2f, s / 2f - (p.descent() + p.ascent()) / 2, p)
        return save(dir, "st-$key", b)
    }
}
