package com.whispercppdemo.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/** Local SQLite store: transcript history, personal dictionary and snippets. Nothing leaves the phone. */
class AppDatabase(context: Context) : SQLiteOpenHelper(context, "whisper_live.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE transcripts(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, created_at INTEGER NOT NULL, kind TEXT NOT NULL, " +
                "title TEXT NOT NULL, source TEXT NOT NULL DEFAULT '', language TEXT NOT NULL DEFAULT '', " +
                "model TEXT NOT NULL DEFAULT '', duration_ms INTEGER NOT NULL DEFAULT 0, text TEXT NOT NULL, " +
                "segments TEXT, audio_path TEXT, edited INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL("CREATE INDEX idx_transcripts_created ON transcripts(created_at DESC)")
        db.execSQL(
            "CREATE TABLE dictionary(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, word TEXT NOT NULL UNIQUE COLLATE NOCASE, " +
                "sounds_like TEXT NOT NULL DEFAULT '', starred INTEGER NOT NULL DEFAULT 0, " +
                "learned INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE replacements(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, trigger_text TEXT NOT NULL, " +
                "replacement TEXT NOT NULL, enabled INTEGER NOT NULL DEFAULT 1)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // version 1 is the first schema
    }

    // ------------------------------------------------------------------ transcripts

    fun insertTranscript(t: Transcript): Long {
        val values = ContentValues().apply {
            put("created_at", t.createdAt)
            put("kind", t.kind.name)
            put("title", t.title)
            put("source", t.source)
            put("language", t.language)
            put("model", t.model)
            put("duration_ms", t.durationMs)
            put("text", t.text)
            put("segments", if (t.segments.isEmpty()) null else segmentsToJson(t.segments))
            put("audio_path", t.audioPath)
            put("edited", if (t.edited) 1 else 0)
        }
        return writableDatabase.insert("transcripts", null, values)
    }

    /** Replaces the text (and optionally the segments / audio) of an existing transcript, e.g. after a re-transcription. */
    fun replaceResult(id: Long, text: String, segments: List<Segment>, model: String, language: String, durationMs: Long) {
        val values = ContentValues().apply {
            put("text", text)
            put("segments", if (segments.isEmpty()) null else segmentsToJson(segments))
            put("model", model)
            put("language", language)
            put("duration_ms", durationMs)
            put("edited", 0)
        }
        writableDatabase.update("transcripts", values, "id = ?", arrayOf(id.toString()))
    }

    fun updateText(id: Long, text: String, segments: List<Segment>) {
        val values = ContentValues().apply {
            put("text", text)
            put("segments", if (segments.isEmpty()) null else segmentsToJson(segments))
            put("edited", 1)
        }
        writableDatabase.update("transcripts", values, "id = ?", arrayOf(id.toString()))
    }

    fun updateTitle(id: Long, title: String) {
        val values = ContentValues().apply { put("title", title) }
        writableDatabase.update("transcripts", values, "id = ?", arrayOf(id.toString()))
    }

    fun setAudioPath(id: Long, path: String?) {
        val values = ContentValues().apply { put("audio_path", path) }
        writableDatabase.update("transcripts", values, "id = ?", arrayOf(id.toString()))
    }

    fun deleteTranscript(id: Long) {
        writableDatabase.delete("transcripts", "id = ?", arrayOf(id.toString()))
    }

    fun getTranscript(id: Long): Transcript? {
        readableDatabase.rawQuery(
            "SELECT id, created_at, kind, title, source, language, model, duration_ms, text, segments, audio_path, edited " +
                "FROM transcripts WHERE id = ?", arrayOf(id.toString())
        ).use { c -> return if (c.moveToFirst()) readTranscript(c) else null }
    }

    fun allTranscripts(): List<Transcript> {
        val list = ArrayList<Transcript>()
        readableDatabase.rawQuery(
            "SELECT id, created_at, kind, title, source, language, model, duration_ms, text, segments, audio_path, edited " +
                "FROM transcripts ORDER BY created_at DESC", null
        ).use { c -> while (c.moveToNext()) list.add(readTranscript(c)) }
        return list
    }

    /** Newest first. [query] is matched against title and text; [kind] filters by type. */
    fun search(query: String, kind: Kind?, limit: Int): List<TranscriptSummary> {
        val where = StringBuilder("1 = 1")
        val args = ArrayList<String>()
        val q = query.trim()
        if (q.isNotEmpty()) {
            val like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            where.append(" AND (title LIKE ? ESCAPE '\\' OR text LIKE ? ESCAPE '\\')")
            args.add(like)
            args.add(like)
        }
        if (kind != null) {
            where.append(" AND kind = ?")
            args.add(kind.name)
        }
        val list = ArrayList<TranscriptSummary>()
        readableDatabase.rawQuery(
            "SELECT id, created_at, kind, title, duration_ms, text, model, language, audio_path, segments " +
                "FROM transcripts WHERE " + where + " ORDER BY created_at DESC LIMIT " + limit,
            args.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    TranscriptSummary(
                        id = c.getLong(0),
                        createdAt = c.getLong(1),
                        kind = Kind.fromName(c.getString(2)),
                        title = c.getString(3),
                        durationMs = c.getLong(4),
                        snippet = snippet(c.getString(5), q),
                        model = c.getString(6),
                        language = c.getString(7),
                        hasAudio = !c.isNull(8),
                        hasSegments = !c.isNull(9)
                    )
                )
            }
        }
        return list
    }

    private fun snippet(text: String, query: String): String {
        val flat = text.replace('\n', ' ')
        if (query.isNotEmpty()) {
            val at = flat.indexOf(query, ignoreCase = true)
            if (at > 60) {
                return "..." + flat.substring(at - 40).take(200)
            }
        }
        return flat.take(200)
    }

    private fun readTranscript(c: android.database.Cursor): Transcript = Transcript(
        id = c.getLong(0),
        createdAt = c.getLong(1),
        kind = Kind.fromName(c.getString(2)),
        title = c.getString(3),
        source = c.getString(4),
        language = c.getString(5),
        model = c.getString(6),
        durationMs = c.getLong(7),
        text = c.getString(8),
        segments = if (c.isNull(9)) emptyList() else segmentsFromJson(c.getString(9)),
        audioPath = if (c.isNull(10)) null else c.getString(10),
        edited = c.getInt(11) != 0
    )

    private fun segmentsToJson(segments: List<Segment>): String {
        val array = JSONArray()
        for (s in segments) {
            array.put(JSONObject().put("s", s.startMs).put("e", s.endMs).put("t", s.text))
        }
        return array.toString()
    }

    private fun segmentsFromJson(json: String): List<Segment> {
        val array = JSONArray(json)
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            Segment(o.getLong("s"), o.getLong("e"), o.getString("t"))
        }
    }

    // ------------------------------------------------------------------ dictionary

    fun dictionary(): List<DictEntry> {
        val list = ArrayList<DictEntry>()
        readableDatabase.rawQuery(
            "SELECT id, word, sounds_like, starred, learned FROM dictionary ORDER BY starred DESC, word COLLATE NOCASE", null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    DictEntry(
                        c.getLong(0), c.getString(1),
                        c.getString(2).split('\n').map { it.trim() }.filter { it.isNotEmpty() },
                        c.getInt(3) != 0, c.getInt(4) != 0
                    )
                )
            }
        }
        return list
    }

    /** Adds a word, or merges [soundsLike] spellings into the existing entry with the same word. */
    fun upsertWord(word: String, soundsLike: List<String>, starred: Boolean, learned: Boolean) {
        val db = writableDatabase
        val existing = db.rawQuery("SELECT id, sounds_like, starred FROM dictionary WHERE word = ?", arrayOf(word)).use { c ->
            if (c.moveToFirst()) Triple(c.getLong(0), c.getString(1), c.getInt(2)) else null
        }
        if (existing == null) {
            val values = ContentValues().apply {
                put("word", word)
                put("sounds_like", soundsLike.joinToString("\n"))
                put("starred", if (starred) 1 else 0)
                put("learned", if (learned) 1 else 0)
                put("created_at", System.currentTimeMillis())
            }
            db.insert("dictionary", null, values)
        } else {
            val merged = (existing.second.split('\n') + soundsLike).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val values = ContentValues().apply {
                put("word", word)
                put("sounds_like", merged.joinToString("\n"))
                put("starred", if (starred || existing.third != 0) 1 else 0)
            }
            db.update("dictionary", values, "id = ?", arrayOf(existing.first.toString()))
        }
    }

    fun setWordStarred(id: Long, starred: Boolean) {
        val values = ContentValues().apply { put("starred", if (starred) 1 else 0) }
        writableDatabase.update("dictionary", values, "id = ?", arrayOf(id.toString()))
    }

    fun setSoundsLike(id: Long, soundsLike: List<String>) {
        val values = ContentValues().apply { put("sounds_like", soundsLike.joinToString("\n")) }
        writableDatabase.update("dictionary", values, "id = ?", arrayOf(id.toString()))
    }

    fun deleteWord(id: Long) {
        writableDatabase.delete("dictionary", "id = ?", arrayOf(id.toString()))
    }

    // ------------------------------------------------------------------ replacements (snippets)

    fun replacements(): List<Replacement> {
        val list = ArrayList<Replacement>()
        readableDatabase.rawQuery("SELECT id, trigger_text, replacement, enabled FROM replacements ORDER BY id", null).use { c ->
            while (c.moveToNext()) {
                list.add(Replacement(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3) != 0))
            }
        }
        return list
    }

    fun addReplacement(trigger: String, text: String) {
        val values = ContentValues().apply {
            put("trigger_text", trigger)
            put("replacement", text)
            put("enabled", 1)
        }
        writableDatabase.insert("replacements", null, values)
    }

    fun setReplacementEnabled(id: Long, enabled: Boolean) {
        val values = ContentValues().apply { put("enabled", if (enabled) 1 else 0) }
        writableDatabase.update("replacements", values, "id = ?", arrayOf(id.toString()))
    }

    fun deleteReplacement(id: Long) {
        writableDatabase.delete("replacements", "id = ?", arrayOf(id.toString()))
    }
}
