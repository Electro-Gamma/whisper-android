package com.whispercppdemo.text

import com.whispercppdemo.data.DictEntry
import com.whispercppdemo.data.Replacement

/** A mis-recognised phrase the user corrected, and what they changed it to. */
data class Correction(val from: String, val to: String)

/**
 * Compiled dictionary + snippet rules. Create one whenever the rules change and call [apply] on every transcript.
 *  1. Dictionary "sounds like" spellings are replaced by the dictionary word (spelled the way the user wants it).
 *  2. Snippets replace a trigger phrase by saved text ("\n" = new line).
 */
class TextRules(dictionary: List<DictEntry>, replacements: List<Replacement>) {
    private class Rule(val pattern: Regex, val replacement: String)

    private val rules: List<Rule>
    private val hasNewlineRules: Boolean

    init {
        val list = ArrayList<Rule>()
        val soundsLike = ArrayList<Pair<String, String>>()
        for (entry in dictionary) {
            for (spelling in entry.soundsLike) {
                if (spelling.isNotBlank() && spelling.trim() != entry.word) {
                    soundsLike.add(spelling.trim() to entry.word)
                }
            }
        }
        // longer phrases first so "cube control" wins over "cube"
        for ((from, to) in soundsLike.sortedByDescending { it.first.length }) {
            list.add(Rule(phraseRegex(from), Regex.escapeReplacement(to)))
        }
        var newline = false
        for (r in replacements.filter { it.enabled && it.trigger.isNotBlank() }.sortedByDescending { it.trigger.length }) {
            val text = r.text.replace("\\n", "\n")
            if (text.contains('\n')) {
                newline = true
            }
            list.add(Rule(phraseRegex(r.trigger.trim()), Regex.escapeReplacement(text)))
        }
        rules = list
        hasNewlineRules = newline
    }

    val isEmpty: Boolean get() = rules.isEmpty()

    fun apply(text: String): String {
        if (rules.isEmpty() || text.isEmpty()) {
            return text
        }
        var result = text
        for (rule in rules) {
            result = rule.pattern.replace(result, rule.replacement)
        }
        if (hasNewlineRules) {
            result = result.replace(AROUND_NEWLINE, "\n")
        }
        return result.trim()
    }

    companion object {
        private val AROUND_NEWLINE = Regex("""[ \t]*\n[ \t]*""")
        private const val EDGE_BEFORE = """(?<![\p{L}\p{N}])"""
        private const val EDGE_AFTER = """(?![\p{L}\p{N}])"""

        /** Whole-word, case-insensitive match of a phrase; any run of whitespace matches between its words. */
        fun phraseRegex(phrase: String): Regex {
            val body = phrase.trim().split(Regex("""\s+""")).joinToString("""\s+""") { Regex.escape(it) }
            return Regex(EDGE_BEFORE + body + EDGE_AFTER, setOf(RegexOption.IGNORE_CASE))
        }
    }
}

object TextProcessor {
    private val WORD = Regex("""[\p{L}\p{N}]+(?:['’\-][\p{L}\p{N}]+)*""")
    private const val MAX_DIFF_CELLS = 4_000_000L
    private const val MAX_HUNK_WORDS = 4

    /**
     * Vocabulary hint for Whisper: starred words first, then the others, as "a, b, c", limited to [maxChars].
     * (The model only keeps ~220 tokens of prompt, so the most important words must come first.)
     */
    fun buildPrompt(entries: List<DictEntry>, maxChars: Int = 600): String {
        val sb = StringBuilder()
        val seen = HashSet<String>()
        for (e in entries.sortedByDescending { it.starred }) {
            val word = e.word.trim()
            if (word.isEmpty() || !seen.add(word.lowercase())) {
                continue
            }
            val extra = if (sb.isEmpty()) word.length else word.length + 2
            if (sb.length + extra > maxChars) {
                break
            }
            if (sb.isNotEmpty()) {
                sb.append(", ")
            }
            sb.append(word)
        }
        return sb.toString()
    }

    fun words(text: String): List<String> = WORD.findAll(text).map { it.value }.toList()

    /**
     * Finds what the user changed between the recognised text and their edited version: every place where 1-4 words
     * were replaced by 1-4 different words. Pure insertions and deletions are ignored.
     */
    fun learn(original: String, edited: String): List<Correction> {
        val a = words(original)
        val b = words(edited)
        // trim the common beginning and end so only the edited region is compared
        var start = 0
        while (start < a.size && start < b.size && a[start] == b[start]) {
            start++
        }
        var endA = a.size
        var endB = b.size
        while (endA > start && endB > start && a[endA - 1] == b[endB - 1]) {
            endA--
            endB--
        }
        val x = a.subList(start, endA)
        val y = b.subList(start, endB)
        if (x.isEmpty() || y.isEmpty() || x.size.toLong() * y.size > MAX_DIFF_CELLS) {
            return if (x.isNotEmpty() && y.isNotEmpty() && x.size <= MAX_HUNK_WORDS && y.size <= MAX_HUNK_WORDS) {
                listOf(Correction(x.joinToString(" "), y.joinToString(" ")))
            } else {
                emptyList()
            }
        }
        val n = x.size
        val m = y.size
        val lcs = IntArray((n + 1) * (m + 1))
        val w = m + 1
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                lcs[i * w + j] = if (x[i] == y[j]) lcs[(i + 1) * w + j + 1] + 1
                else maxOf(lcs[(i + 1) * w + j], lcs[i * w + j + 1])
            }
        }
        val result = ArrayList<Correction>()
        val removed = ArrayList<String>()
        val added = ArrayList<String>()
        fun flush() {
            if (removed.isNotEmpty() && added.isNotEmpty() && removed.size <= MAX_HUNK_WORDS && added.size <= MAX_HUNK_WORDS) {
                val from = removed.joinToString(" ")
                val to = added.joinToString(" ")
                if (from != to) {
                    result.add(Correction(from, to))
                }
            }
            removed.clear()
            added.clear()
        }
        var i = 0
        var j = 0
        while (i < n || j < m) {
            if (i < n && j < m && x[i] == y[j]) {
                flush()
                i++
                j++
            } else if (j < m && (i == n || lcs[i * w + j + 1] >= lcs[(i + 1) * w + j])) {
                added.add(y[j++])
            } else {
                removed.add(x[i++])
            }
        }
        flush()
        return result.distinct()
    }
}
