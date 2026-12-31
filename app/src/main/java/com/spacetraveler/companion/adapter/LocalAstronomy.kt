package com.spacetraveler.companion.adapter

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.spacetraveler.companion.AstronomyCard
import com.spacetraveler.companion.CompanionCommand
import com.spacetraveler.starmap.SkySearchIndex
import java.io.File
import java.net.URI
import java.security.MessageDigest

/** Optional desktop-compiled index. Called on IO only, once per addressed question. */
internal object LocalAstronomy {
    private const val QUERY = """
        SELECT c.name,c.kind,c.body,c.source,c.credit
        FROM aliases a JOIN cards c ON c.id=a.card_id
        WHERE a.term=? LIMIT 2
    """

    // 别名表的主键是 (term, card_id)。按卡片逐行 LEFT JOIN 时，部分设备会对每张卡
    // 扫描整张别名表。两次顺序读取可兼容只读的旧资料包，无须给用户的库建索引。
    private const val SEARCH_ALIASES = """
        SELECT card_id, group_concat(term, '|') FROM aliases GROUP BY card_id
    """
    private const val SEARCH_CARDS = """
        SELECT c.uid, c.name, c.kind, c.id FROM cards c
        WHERE c.uid NOT LIKE 'concept:%' OR c.uid IN ('concept:milky-way','concept:local-group')
        ORDER BY c.id
    """

    private val version by lazy { Regex("[a-f0-9]{64}") }
    private var snapshot: File? = null
    private var missing = false

    @Synchronized
    private fun bundled(context: Context): File? {
        snapshot?.takeIf { it.isFile }?.let { return it }
        if (missing) return null
        val hash = try {
            context.assets.open("astronomy/sha256.txt").bufferedReader().use { it.readText().trim() }
        } catch (_: java.io.FileNotFoundException) {
            missing = true
            return null
        }
        require(version.matches(hash))
        val dir = File(context.cacheDir, "astronomy").apply { mkdirs() }
        val file = File(dir, "$hash.db")
        if (!file.isFile) {
            val tmp = File.createTempFile("knowledge", ".tmp", dir)
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                context.assets.open("astronomy/knowledge.db").use { input ->
                    java.security.DigestOutputStream(tmp.outputStream(), digest).use { input.copyTo(it) }
                }
                check(digest.digest().joinToString("") { "%02x".format(it) } == hash)
                check(tmp.renameTo(file))
            } finally {
                tmp.delete()
            }
        }
        snapshot = file
        return file
    }

    private fun database(context: Context) =
        File(context.filesDir, "astronomy/knowledge.db").takeIf { it.isFile } ?: bundled(context)

    /** 与问答共用覆盖包、版本和摘要校验。只读名称与别名，正文在锁定时按 UID 读取。 */
    fun searchIndex(context: Context): SkySearchIndex {
        val file = database(context) ?: return SkySearchIndex(emptyList())
        val cards = ArrayList<SkySearchIndex.Card>()
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            require(db.version == 1)
            val aliases = HashMap<Long, String>()
            db.rawQuery(SEARCH_ALIASES, null).use { rows ->
                while (rows.moveToNext()) aliases[rows.getLong(0)] = rows.getString(1).orEmpty()
            }
            db.rawQuery(SEARCH_CARDS, null).use { rows ->
                while (rows.moveToNext()) {
                    cards += SkySearchIndex.Card(
                        rows.getString(0), rows.getString(1), rows.getString(2),
                        aliases.remove(rows.getLong(3)).orEmpty().split('|'),
                    )
                }
            }
        }
        return SkySearchIndex(cards)
    }

    fun summary(context: Context, uid: String): String? {
        val file = database(context) ?: return null
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT body FROM cards WHERE uid=?", arrayOf(uid)).use {
                if (it.moveToFirst()) it.getString(0).lineSequence().firstOrNull() else null
            }
        }
    }

    fun lookup(context: Context, topic: String): AstronomyCard? {
        if (topic.length !in 1..160) return null
        val key = CompanionCommand.normalize(topic)
        return try {
            val file = database(context) ?: return null
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                require(db.version == 1)
                db.rawQuery(QUERY, arrayOf(key)).use { cursor ->
                    if (cursor.count != 1 || !cursor.moveToFirst()) return null
                    val source = URI(cursor.getString(3))
                    require(source.scheme == "https" && source.host != null && source.userInfo == null)
                    val name = cursor.getString(0)
                    Log.i("SpaceTraveler", "BIRD-CARD: 本地资料命中 $name")
                    AstronomyCard(listOf(name), cursor.getString(1), cursor.getString(2),
                        source.toASCIIString(), "", name, cursor.getString(4))
                }
            }
        } catch (error: Exception) {
            Log.w("SpaceTraveler", "BIRD-CARD: 本地索引不可读，回退到内置目录", error)
            null
        }
    }
}
