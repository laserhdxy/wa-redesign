package dev.waremake.app.data

import android.content.Context
import androidx.room.*

@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey val jid: String,
    val name: String? = null,
    val isGroup: Boolean = false,
    val lastTs: Long = 0,
    val lastText: String? = null,
    val lastFromMe: Boolean = false,
    val unread: Int = 0,
    val avatarPath: String? = null,
    val avatarCheckedAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val pinned: Long = 0,          // >0 = angeheftet (Zeitstempel)
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
    val members: String? = null,                                   // Gruppen: JSON-Array der Mitglieder-JIDs
)

@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val jid: String,
    val name: String? = null,
    val notify: String? = null,
    val verified: String? = null,
)

@Entity(tableName = "messages", indices = [Index(value = ["chatJid", "ts"])])
data class MessageEntity(
    @PrimaryKey val id: String,
    val chatJid: String,
    val fromMe: Boolean,
    val senderJid: String?,
    val ts: Long,
    val kind: String,          // text, ptt, audio, image, video, gif, document, sticker, contact, location, poll, other, deleted
    val text: String?,
    val seconds: Int = 0,
    val mediaPath: String? = null,
    val mediaState: Int = 0,   // 0 nichts, 1 lädt, 2 da, 3 nicht verfügbar
    val raw: String? = null,   // WAMessage (BufferJSON) für späteren Download
    @ColumnInfo(defaultValue = "0") val status: Int = 0,   // eigene: 2 gesendet, 3 zugestellt, 4 gelesen, 5 abgespielt
    val thumb: String? = null,  // Base64-JPEG-Vorschau (Fotos/Videos)
    val wave: String? = null,   // Base64-Waveform (Sprachnachrichten, 0–100)
    val quote: String? = null,  // JSON {id, sender, fromMe, text} der zitierten Nachricht
)

@Entity(tableName = "calls")
data class CallEntity(@PrimaryKey val id: String, val jid: String, val ts: Long, val status: String, val video: Boolean)

@Entity(tableName = "stories")
data class StoryEntity(@PrimaryKey val id: String, val sender: String, val ts: Long, val kind: String, val text: String?, val seen: Boolean = false)

@Entity(tableName = "reactions", primaryKeys = ["msgId", "sender"])
data class ReactionEntity(val msgId: String, val sender: String, val emoji: String, val ts: Long)

@Entity(tableName = "folders")
data class FolderEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val ord: Int = 0)

@Entity(tableName = "folder_chats", primaryKeys = ["folderId", "jid"])
data class FolderChatEntity(val folderId: Long, val jid: String)

@Entity(tableName = "saved")
data class SavedEntity(@PrimaryKey val msgId: String, val ts: Long)

@Entity(tableName = "receipts", primaryKeys = ["msgId", "user"])
data class ReceiptEntity(val msgId: String, val user: String, val delivered: Long = 0, val read: Long = 0)

@Entity(tableName = "kv")
data class KvEntity(@PrimaryKey val k: String, val v: String?)

data class Stats(val sent: Int?, val recv: Int?, val voice: Int?, val voiceSec: Int?, val media: Int?, val first: Long?)
data class KeyCount(val k: Int, val n: Int)
data class JidCount(val j: String, val n: Int)

data class JidAvatar(val jid: String, val avatarPath: String?)

data class ChatRow(
    @Embedded val chat: ChatEntity,
    val contactName: String?,
)

data class MessageRow(
    @Embedded val msg: MessageEntity,
    val senderName: String?,
    val quoteName: String? = null,
)

@Dao
interface WaDao {
    // ---- Chats ----
    @Query("""SELECT c.*, COALESCE(NULLIF(k.name,''), NULLIF(k.notify,''), NULLIF(k.verified,'')) AS contactName
              FROM chats c LEFT JOIN contacts k ON k.jid = c.jid
              WHERE c.lastTs > 0 AND c.jid != '0@s.whatsapp.net' ORDER BY c.lastTs DESC""")
    suspend fun chatList(): List<ChatRow>

    @Query("""SELECT c.*, COALESCE(NULLIF(k.name,''), NULLIF(k.notify,''), NULLIF(k.verified,'')) AS contactName
              FROM chats c LEFT JOIN contacts k ON k.jid = c.jid WHERE c.jid = :jid""")
    suspend fun chatOnce(jid: String): ChatRow?

    @Query("""SELECT c.*, COALESCE(NULLIF(k.name,''), NULLIF(k.notify,''), NULLIF(k.verified,'')) AS contactName
              FROM chats c LEFT JOIN contacts k ON k.jid = c.jid WHERE c.jid = :jid""")
    suspend fun chatRow(jid: String): ChatRow?

    @Query("SELECT * FROM chats WHERE jid = :jid")
    suspend fun chat(jid: String): ChatEntity?

    @Upsert suspend fun upsertChat(c: ChatEntity)

    @Query("DELETE FROM chats WHERE jid = :jid") suspend fun deleteChat(jid: String)

    @Query("UPDATE chats SET unread = 0 WHERE jid = :jid") suspend fun markRead(jid: String)

    @Query("UPDATE chats SET avatarPath = :path, avatarCheckedAt = :at WHERE jid = :jid")
    suspend fun setAvatar(jid: String, path: String?, at: Long)

    @Query("""SELECT jid FROM chats WHERE lastTs > 0 AND avatarCheckedAt < :before
              ORDER BY lastTs DESC LIMIT :n""")
    suspend fun chatsNeedingAvatar(before: Long, n: Int): List<String>

    // ---- Kontakte ----
    @Query("SELECT * FROM contacts WHERE jid = :jid") suspend fun contact(jid: String): ContactEntity?
    @Upsert suspend fun upsertContact(c: ContactEntity)
    @Query("DELETE FROM contacts WHERE jid = :jid") suspend fun deleteContact(jid: String)

    // ---- Nachrichten ----
    @Query("""SELECT m.*, COALESCE(NULLIF(k.name,''), NULLIF(k.notify,''), NULLIF(k.verified,'')) AS senderName,
              COALESCE(NULLIF(q.name,''), NULLIF(q.notify,'')) AS quoteName
              FROM messages m LEFT JOIN contacts k ON k.jid = m.senderJid
              LEFT JOIN contacts q ON m.quote IS NOT NULL AND q.jid = json_extract(m.quote, '$.sender')
              WHERE m.chatJid = :jid ORDER BY m.ts DESC, m.rowid DESC LIMIT :limit""")
    suspend fun messages(jid: String, limit: Int): List<MessageRow>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(m: MessageEntity): Long

    @Query("SELECT * FROM messages WHERE id = :id") suspend fun message(id: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE chatJid = :jid ORDER BY ts DESC, rowid DESC LIMIT 1")
    suspend fun lastMessage(jid: String): MessageEntity?

    @Query("UPDATE messages SET mediaPath = :path, mediaState = :state WHERE id = :id")
    suspend fun setMedia(id: String, path: String?, state: Int)

    @Query("UPDATE messages SET mediaState = :state WHERE id = :id")
    suspend fun setMediaState(id: String, state: Int)

    @Query("UPDATE messages SET status = :status WHERE id = :id AND status < :status") suspend fun raiseStatus(id: String, status: Int)

    // ---- Anrufe / Status ----
    @Upsert suspend fun upsertCall(c: CallEntity)
    @Query("SELECT * FROM calls WHERE id = :id") suspend fun call(id: String): CallEntity?
    @Query("SELECT * FROM calls ORDER BY ts DESC LIMIT 200") suspend fun calls(): List<CallEntity>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertStory(s: StoryEntity): Long
    @Query("SELECT * FROM stories WHERE ts > :since ORDER BY ts DESC") suspend fun stories(since: Long): List<StoryEntity>
    @Query("UPDATE stories SET seen = 1 WHERE sender = :sender") suspend fun markStoriesSeen(sender: String)
    @Query("SELECT * FROM contacts") suspend fun allContacts(): List<ContactEntity>
    @Query("SELECT COUNT(*) FROM chats WHERE archived = 1 AND lastTs > 0") suspend fun archivedCount(): Int

    @Query("UPDATE messages SET text = :text WHERE id = :id") suspend fun setText(id: String, text: String?)
    @Query("UPDATE messages SET kind = 'deleted', text = NULL WHERE id = :id") suspend fun setDeleted(id: String)

    @Query("UPDATE messages SET chatJid = :to WHERE chatJid = :from") suspend fun moveMessages(from: String, to: String)
    @Query("UPDATE messages SET senderJid = :to WHERE senderJid = :from") suspend fun moveSender(from: String, to: String)

    // ---- Schlüssel/Wert (Status, Kopplungscode, …) ----
    @Query("SELECT * FROM kv") suspend fun kvAll(): List<KvEntity>
    @Query("SELECT v FROM kv WHERE k = :k") suspend fun kv(k: String): String?
    @Upsert suspend fun putKv(e: KvEntity)

    // ---- Reaktionen ----
    @Upsert suspend fun putReaction(r: ReactionEntity)
    @Query("DELETE FROM reactions WHERE msgId = :id AND sender = :sender") suspend fun delReaction(id: String, sender: String)
    @Query("SELECT r.* FROM reactions r JOIN messages m ON m.id = r.msgId WHERE m.chatJid = :jid") suspend fun reactionsFor(jid: String): List<ReactionEntity>

    // ---- Ordner ----
    @Query("SELECT * FROM folders ORDER BY ord, id") suspend fun folders(): List<FolderEntity>
    @Insert suspend fun addFolder(f: FolderEntity): Long
    @Query("DELETE FROM folders WHERE id = :id") suspend fun delFolder(id: Long)
    @Query("DELETE FROM folder_chats WHERE folderId = :id") suspend fun clearFolder(id: Long)
    @Query("SELECT * FROM folder_chats") suspend fun folderChats(): List<FolderChatEntity>
    @Upsert suspend fun putFolderChat(f: FolderChatEntity)
    @Query("DELETE FROM folder_chats WHERE folderId = :id AND jid = :jid") suspend fun delFolderChat(id: Long, jid: String)

    // ---- Empfangsbestätigungen (Gruppen) ----
    @Upsert suspend fun putReceipt(r: ReceiptEntity)
    @Query("SELECT * FROM messages WHERE fromMe = 1 AND raw IS NOT NULL") suspend fun ownWithRaw(): List<MessageEntity>
    /** Einzelchats: eigene Nachrichten vor der letzten fremden Nachricht gelten als gelesen. */
    @Query("""UPDATE messages SET status = 4 WHERE fromMe = 1 AND status < 4 AND chatJid NOT LIKE '%@g.us'
              AND ts <= (SELECT MAX(i.ts) FROM messages i WHERE i.chatJid = messages.chatJid AND i.fromMe = 0)""")
    suspend fun deriveRead(): Int
    @Query("""SELECT mediaPath FROM messages WHERE kind = 'sticker' AND mediaPath IS NOT NULL GROUP BY mediaPath ORDER BY MAX(ts) DESC LIMIT 60""")
    suspend fun recentStickers(): List<String>

    // ---- Statistik ----
    @Query("""SELECT SUM(fromMe = 1) AS sent, SUM(fromMe = 0) AS recv, SUM(kind IN ('ptt','audio')) AS voice, SUM(CASE WHEN kind IN ('ptt','audio') THEN seconds ELSE 0 END) AS voiceSec,
              SUM(kind IN ('image','video','gif','sticker','document')) AS media, MIN(ts) AS first FROM messages WHERE chatJid = :jid""")
    suspend fun chatStats(jid: String): Stats
    @Query("""SELECT SUM(fromMe = 1) AS sent, SUM(fromMe = 0) AS recv, SUM(kind IN ('ptt','audio')) AS voice, SUM(CASE WHEN kind IN ('ptt','audio') THEN seconds ELSE 0 END) AS voiceSec,
              SUM(kind IN ('image','video','gif','sticker','document')) AS media, MIN(ts) AS first FROM messages WHERE chatJid != '0@s.whatsapp.net'""")
    suspend fun allStats(): Stats
    @Query("SELECT CAST(strftime('%H', ts, 'unixepoch', 'localtime') AS INTEGER) AS k, COUNT(*) AS n FROM messages WHERE chatJid = :jid GROUP BY k")
    suspend fun chatHours(jid: String): List<KeyCount>
    @Query("SELECT CAST(strftime('%H', ts, 'unixepoch', 'localtime') AS INTEGER) AS k, COUNT(*) AS n FROM messages WHERE fromMe = 1 GROUP BY k")
    suspend fun myHours(): List<KeyCount>
    @Query("SELECT senderJid AS j, COUNT(*) AS n FROM messages WHERE chatJid = :jid AND fromMe = 0 AND senderJid IS NOT NULL GROUP BY senderJid ORDER BY n DESC LIMIT 5")
    suspend fun topSenders(jid: String): List<JidCount>
    @Query("SELECT chatJid AS j, COUNT(*) AS n FROM messages WHERE chatJid != '0@s.whatsapp.net' GROUP BY chatJid ORDER BY n DESC LIMIT 10")
    suspend fun topChats(): List<JidCount>
    @Query("SELECT jid, avatarPath FROM chats WHERE avatarPath IS NOT NULL") suspend fun avatarPaths(): List<JidAvatar>
    @Query("SELECT * FROM receipts WHERE msgId = :id") suspend fun receiptsOf(id: String): List<ReceiptEntity>
    @Query("SELECT r.* FROM receipts r JOIN messages m ON m.id = r.msgId WHERE m.chatJid = :jid") suspend fun receiptsFor(jid: String): List<ReceiptEntity>
    @Query("UPDATE messages SET status = :status WHERE id = :id") suspend fun setStatus(id: String, status: Int)

    // ---- Später lesen ----
    @Upsert suspend fun save(s: SavedEntity)
    @Query("DELETE FROM saved WHERE msgId = :id") suspend fun unsave(id: String)
    @Query("SELECT msgId FROM saved") suspend fun savedIds(): List<String>
    @Query("""SELECT m.*, COALESCE(NULLIF(k.name,''), NULLIF(k.notify,''), NULLIF(k.verified,'')) AS senderName
              FROM saved s JOIN messages m ON m.id = s.msgId LEFT JOIN contacts k ON k.jid = m.senderJid ORDER BY s.ts DESC""")
    suspend fun savedMessages(): List<MessageRow>

    // ---- Chat-Info / Medien / Stummschalten ----
    @Query("SELECT * FROM messages WHERE chatJid = :jid AND kind IN ('image','sticker') AND mediaPath IS NOT NULL ORDER BY ts DESC LIMIT 60")
    suspend fun mediaOf(jid: String): List<MessageEntity>
    @Query("SELECT DISTINCT chatJid FROM messages WHERE kind IN ('image','video','gif','ptt','audio','document','sticker')") suspend fun mediaChats(): List<String>
    @Query("UPDATE chats SET pinned = :p WHERE jid = :jid") suspend fun setPinned(jid: String, p: Long)
    @Query("UPDATE chats SET archived = :a WHERE jid = :jid") suspend fun setArchived(jid: String, a: Boolean)

    // ---- Suche (FTS4-Tabelle msg_fts, angelegt in [AppDb.ftsCallback]) ----
    @RawQuery suspend fun searchRaw(q: androidx.sqlite.db.SupportSQLiteQuery): List<MessageRow>
}

val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE chats ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE chats ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE chats ADD COLUMN members TEXT")
        db.execSQL("ALTER TABLE messages ADD COLUMN status INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE messages ADD COLUMN thumb TEXT")
        db.execSQL("ALTER TABLE messages ADD COLUMN wave TEXT")
        db.execSQL("CREATE TABLE IF NOT EXISTS `calls` (`id` TEXT NOT NULL, `jid` TEXT NOT NULL, `ts` INTEGER NOT NULL, `status` TEXT NOT NULL, `video` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `stories` (`id` TEXT NOT NULL, `sender` TEXT NOT NULL, `ts` INTEGER NOT NULL, `kind` TEXT NOT NULL, `text` TEXT, `seen` INTEGER NOT NULL, PRIMARY KEY(`id`))")
    }
}

val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {   // nur neue Tabellen, nichts wird gelöscht
        db.execSQL("CREATE TABLE IF NOT EXISTS `reactions` (`msgId` TEXT NOT NULL, `sender` TEXT NOT NULL, `emoji` TEXT NOT NULL, `ts` INTEGER NOT NULL, PRIMARY KEY(`msgId`, `sender`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `folders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `ord` INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `folder_chats` (`folderId` INTEGER NOT NULL, `jid` TEXT NOT NULL, PRIMARY KEY(`folderId`, `jid`))")
        db.execSQL("ALTER TABLE messages ADD COLUMN quote TEXT")
        db.execSQL("CREATE TABLE IF NOT EXISTS `saved` (`msgId` TEXT NOT NULL, `ts` INTEGER NOT NULL, PRIMARY KEY(`msgId`))")
    }
}

val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {   // nur neue Tabelle
        db.execSQL("CREATE TABLE IF NOT EXISTS `receipts` (`msgId` TEXT NOT NULL, `user` TEXT NOT NULL, `delivered` INTEGER NOT NULL, `read` INTEGER NOT NULL, PRIMARY KEY(`msgId`, `user`))")
    }
}

/** Volltextsuche: FTS4 über messages.text, außerhalb von Rooms Schema (Room prüft fremde Tabellen nicht). Idempotent. */
fun ensureFts(db: androidx.sqlite.db.SupportSQLiteDatabase) {
    val exists = db.query("SELECT 1 FROM sqlite_master WHERE name = 'msg_fts'").use { it.moveToFirst() }
    if (exists) return
    db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS msg_fts USING fts4(content=\"messages\", text, tokenize=unicode61 \"remove_diacritics=1\")")
    db.execSQL("CREATE TRIGGER IF NOT EXISTS msg_fts_bu BEFORE UPDATE ON messages BEGIN DELETE FROM msg_fts WHERE docid = old.rowid; END")
    db.execSQL("CREATE TRIGGER IF NOT EXISTS msg_fts_bd BEFORE DELETE ON messages BEGIN DELETE FROM msg_fts WHERE docid = old.rowid; END")
    db.execSQL("CREATE TRIGGER IF NOT EXISTS msg_fts_au AFTER UPDATE ON messages BEGIN INSERT INTO msg_fts(docid, text) VALUES (new.rowid, new.text); END")
    db.execSQL("CREATE TRIGGER IF NOT EXISTS msg_fts_ai AFTER INSERT ON messages BEGIN INSERT INTO msg_fts(docid, text) VALUES (new.rowid, new.text); END")
    db.execSQL("INSERT INTO msg_fts(msg_fts) VALUES ('rebuild')")
}

/** UI-Prozess: wird bei jeder Änderung aus dem :node-Prozess hochgezählt (Broadcast) → Bildschirme laden neu. */
object DbVersion { val v = kotlinx.coroutines.flow.MutableStateFlow(0); val kv = kotlinx.coroutines.flow.MutableStateFlow(0) }

@Database(entities = [ChatEntity::class, ContactEntity::class, MessageEntity::class, KvEntity::class, CallEntity::class, StoryEntity::class,
    ReactionEntity::class, FolderEntity::class, FolderChatEntity::class, SavedEntity::class, ReceiptEntity::class], version = DbBackup.VERSION, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): WaDao

    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(ctx: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.also { DbBackup.beforeMigration(ctx) }.databaseBuilder(ctx.applicationContext, AppDb::class.java, "wa.db")
                .enableMultiInstanceInvalidation()   // UI-Prozess und :node-Prozess teilen die DB
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)   // NIE destruktiv: der History-Sync kommt nur einmal
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) { runCatching { ensureFts(db) } }
                })
                .build().also { inst = it }
        }

        /** Demo mode: completely separate database file (demo.db), only used by the UI process. The real wa.db is never touched. */
        @Volatile private var demoInst: AppDb? = null
        fun demo(ctx: Context): AppDb = demoInst ?: synchronized(this) {
            demoInst ?: Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "demo.db")
                .fallbackToDestructiveMigration()   // demo data only, regenerated on demand
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) { runCatching { ensureFts(db) } }
                })
                .build().also { demoInst = it }
        }
    }
}

/** Sicherungen ohne `run-as`: konsistenter Schnappschuss per VACUUM INTO (in den externen App-Ordner, per ADB lesbar). */
object DbBackup {
    const val VERSION = 4
    fun snapshot(ctx: Context, dest: java.io.File) {
        val f = ctx.getDatabasePath("wa.db"); if (!f.exists()) return
        // erst intern (SQLite legt Dateien mit 0600 an), dann normal kopieren → per ADB lesbar
        val tmp = java.io.File(ctx.cacheDir, "snap.db").apply { delete() }
        android.database.sqlite.SQLiteDatabase.openDatabase(f.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("VACUUM INTO ?", arrayOf(tmp.path))
        }
        tmp.copyTo(dest, overwrite = true); tmp.delete()
    }
    /** Vor jeder Migration (DB-Version < VERSION): Kopie nach files/backup/wa-v<alt>-<zeit>.db. Läuft vor Room. */
    fun beforeMigration(ctx: Context) {
        runCatching {
            val f = ctx.getDatabasePath("wa.db"); if (!f.exists()) return
            val v = android.database.sqlite.SQLiteDatabase.openDatabase(f.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { it.version }
            if (v in 1 until VERSION) {
                val dir = java.io.File(ctx.getExternalFilesDir(null), "backup").apply { mkdirs() }
                snapshot(ctx, java.io.File(dir, "wa-v$v-${System.currentTimeMillis()}.db"))
            }
        }.onFailure { android.util.Log.w("WA-BACKUP", "sicherung vor migration fehlgeschlagen", it) }
    }
}
