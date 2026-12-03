package com.whispercppdemo.export

import com.whispercppdemo.data.Segment
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExportMeta(
    val title: String,
    val createdAt: Long,
    val kind: String,
    val model: String,
    val language: String,
    val durationMs: Long,
    val source: String
)

enum class ExportFormat(val label: String, val extension: String, val needsSegments: Boolean) {
    TXT("Plain text (.txt)", "txt", false),
    MARKDOWN("Markdown (.md)", "md", false),
    SRT("Subtitles (.srt)", "srt", true),
    VTT("WebVTT (.vtt)", "vtt", true),
    JSON("JSON (.json)", "json", false)
}

/** Builds the text of every export format. Pure functions, no Android dependencies. */
object Exporter {
    fun build(format: ExportFormat, meta: ExportMeta, text: String, segments: List<Segment>): String = when (format) {
        ExportFormat.TXT -> toTxt(meta, text)
        ExportFormat.MARKDOWN -> toMarkdown(meta, text, segments)
        ExportFormat.SRT -> toSrt(segments)
        ExportFormat.VTT -> toVtt(segments)
        ExportFormat.JSON -> toJson(meta, text, segments)
    }

    fun formatTimestamp(ms: Long, decimalSeparator: Char): String {
        val total = ms.coerceAtLeast(0L)
        val h = total / 3_600_000
        val m = total / 60_000 % 60
        val s = total / 1000 % 60
        val milli = total % 1000
        return String.format(Locale.US, "%02d:%02d:%02d%c%03d", h, m, s, decimalSeparator, milli)
    }

    fun formatClock(ms: Long): String {
        val total = ms.coerceAtLeast(0L) / 1000
        val h = total / 3600
        val m = total / 60 % 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
    }

    private fun date(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))

    fun toSrt(segments: List<Segment>): String = buildString {
        segments.forEachIndexed { i, seg ->
            append(i + 1).append('\n')
            append(formatTimestamp(seg.startMs, ',')).append(" --> ").append(formatTimestamp(seg.endMs, ',')).append('\n')
            append(seg.text.trim()).append("\n\n")
        }
    }

    fun toVtt(segments: List<Segment>): String = buildString {
        append("WEBVTT\n\n")
        for (seg in segments) {
            append(formatTimestamp(seg.startMs, '.')).append(" --> ").append(formatTimestamp(seg.endMs, '.')).append('\n')
            append(seg.text.trim()).append("\n\n")
        }
    }

    fun toTxt(meta: ExportMeta, text: String): String =
        meta.title + "\n" + date(meta.createdAt) + "\n\n" + text.trim() + "\n"

    fun toMarkdown(meta: ExportMeta, text: String, segments: List<Segment>): String = buildString {
        append("# ").append(meta.title).append("\n\n")
        val parts = ArrayList<String>()
        parts.add(date(meta.createdAt))
        parts.add(meta.kind)
        if (meta.durationMs > 0) parts.add(formatClock(meta.durationMs))
        if (meta.model.isNotEmpty()) parts.add("model " + meta.model)
        if (meta.language.isNotEmpty()) parts.add("language " + meta.language)
        append('*').append(parts.joinToString(" \u00b7 ")).append("*\n\n")
        if (meta.source.isNotEmpty()) append("Source: ").append(meta.source).append("\n\n")
        if (segments.isNotEmpty()) {
            for (seg in segments) {
                append("**[").append(formatClock(seg.startMs)).append("]** ").append(seg.text.trim()).append("\n\n")
            }
        } else {
            append(text.trim()).append('\n')
        }
    }

    private fun jsonString(s: String): String = buildString {
        append('"')
        for (c in s) {
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c < ' ' -> append(String.format(Locale.US, "\\u%04x", c.code))
                else -> append(c)
            }
        }
        append('"')
    }

    fun toJson(meta: ExportMeta, text: String, segments: List<Segment>): String = buildString {
        append("{\n")
        append("  \"title\": ").append(jsonString(meta.title)).append(",\n")
        append("  \"created_at\": ").append(jsonString(date(meta.createdAt))).append(",\n")
        append("  \"kind\": ").append(jsonString(meta.kind)).append(",\n")
        append("  \"model\": ").append(jsonString(meta.model)).append(",\n")
        append("  \"language\": ").append(jsonString(meta.language)).append(",\n")
        append("  \"source\": ").append(jsonString(meta.source)).append(",\n")
        append("  \"duration_ms\": ").append(meta.durationMs).append(",\n")
        append("  \"text\": ").append(jsonString(text)).append(",\n")
        append("  \"segments\": [")
        segments.forEachIndexed { i, seg ->
            append(if (i == 0) "\n" else ",\n")
            append("    {\"start_ms\": ").append(seg.startMs).append(", \"end_ms\": ").append(seg.endMs)
            append(", \"text\": ").append(jsonString(seg.text)).append('}')
        }
        append(if (segments.isEmpty()) "]\n" else "\n  ]\n")
        append("}\n")
    }
}
