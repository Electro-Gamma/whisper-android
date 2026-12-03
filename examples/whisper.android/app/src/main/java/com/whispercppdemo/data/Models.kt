package com.whispercppdemo.data

/** A recognised piece of speech; times are milliseconds from the start of the recording. */
data class Segment(val startMs: Long, val endMs: Long, val text: String)

enum class Kind(val label: String) {
    LIVE("Live"),
    FILE("File"),
    NOTE("Voice note"),
    MEETING("Meeting");

    companion object {
        fun fromName(name: String?): Kind = values().firstOrNull { it.name == name } ?: FILE
    }
}

/** Dictionary entry: [word] is the spelling you want; [soundsLike] are spellings the engine tends to produce instead. */
data class DictEntry(
    val id: Long,
    val word: String,
    val soundsLike: List<String>,
    val starred: Boolean,
    val learned: Boolean
)

/** Snippet / text replacement: [trigger] (a word or phrase) is replaced by [text]. "\n" in [text] means a new line. */
data class Replacement(val id: Long, val trigger: String, val text: String, val enabled: Boolean)

data class TranscriptSummary(
    val id: Long,
    val createdAt: Long,
    val kind: Kind,
    val title: String,
    val durationMs: Long,
    val snippet: String,
    val model: String,
    val language: String,
    val hasAudio: Boolean,
    val hasSegments: Boolean
)

data class Transcript(
    val id: Long,
    val createdAt: Long,
    val kind: Kind,
    val title: String,
    val source: String,
    val language: String,
    val model: String,
    val durationMs: Long,
    val text: String,
    val segments: List<Segment>,
    val audioPath: String?,
    val edited: Boolean
)
