package mx.keyguard

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

object Trace {
    val loaded = runCatching { System.loadLibrary("keyguard") }.isSuccess
    private external fun matchWord(trace: String, words: String, typing: Boolean): Int
    fun decode(trace: String, words: List<String>, typing: Boolean = false): String? {
        if (!loaded) return null
        val index = matchWord(trace, words.joinToString("\n").lowercase(), typing)
        return words.getOrNull(index)
    }
}

class Words(context: Context, private val data: JSONObject) :
    SQLiteOpenHelper(context, "words.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE words(word TEXT PRIMARY KEY, uses INTEGER NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    val base = data.getJSONArray("words").let { a -> List(a.length()) { a.getString(it) } }
    private val fixes = data.getJSONObject("fix")
    private val phrases = data.getJSONObject("phrases")
    private val following = data.getJSONObject("next")
    private val personal = mutableListOf<String>()
    fun loadPersonal(enabled: Boolean) {
        personal.clear()
        if (enabled) readableDatabase.rawQuery("SELECT word FROM words ORDER BY uses DESC, rowid DESC LIMIT 500",null).use {
            while (it.moveToNext()) personal.add(it.getString(0))
        }
    }
    fun learn(raw: String) {
        val word = raw.lowercase()
        if (word.length !in 3..30 || !word.all { it.isLetter() } || fixes.has(word) || phrases.has(word)) return
        writableDatabase.execSQL("INSERT OR REPLACE INTO words VALUES (?, 1 + COALESCE((SELECT uses FROM words WHERE word=?),0))",arrayOf(word,word))
        writableDatabase.execSQL("DELETE FROM words WHERE rowid IN (SELECT rowid FROM words ORDER BY uses DESC,rowid DESC LIMIT -1 OFFSET 500)")
        loadPersonal(true)
    }
    fun clearWords() {
        writableDatabase.delete("words",null,null)
        personal.clear()
    }
    fun fix(raw: String): String? = if (raw == raw.lowercase() && fixes.has(raw)) fixes.getString(raw) else null
    fun choices(raw: String, previous: String): List<String> {
        val prefix = raw.lowercase()
        if (prefix.isEmpty()) {
            val a = following.optJSONArray(previous.lowercase()) ?: return emptyList()
            return List(a.length()) { a.getString(it) }
        }
        val results = linkedSetOf<String>()
        if (phrases.has(prefix)) results.add(phrases.getString(prefix))
        if (fixes.has(prefix)) results.add(fixes.getString(prefix))
        for (word in personal + base) {
            if (word.startsWith(prefix,true) && word != raw) results.add(word)
            if (results.size >= 3) break
        }
        if (results.size < 3 && prefix.length >= 4 && prefix !in personal)
            Trace.decode(prefix,base,true)?.let { results.add(it) }
        return results.take(3)
    }
}
