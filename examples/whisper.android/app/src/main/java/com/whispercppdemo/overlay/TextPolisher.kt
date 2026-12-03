package com.whispercppdemo.overlay

/**
 * Small, fully offline clean-up applied to dictated text: removes filler sounds and stuttered repeats, fixes
 * spacing, capitalises sentences and closes the last sentence. It is rule based (no language model), so it only
 * does safe, predictable things. "Use raw" in the floating mic puts the untouched text back.
 */
object TextPolisher {
    /** Sounds that are fillers in every language (never real words). */
    private val FILLERS = Regex(
        """(?<![\p{L}\p{N}])(?:u+h+m*|u+m{2,}|e+h+m+|h+m{2,}|m{2,}|euh+|heu+|ä+h+m*)(?![\p{L}\p{N}])[,.]?""",
        RegexOption.IGNORE_CASE
    )

    /** "um" / "er" are real words in Portuguese / German, so they are only removed for English. */
    private val ENGLISH_FILLERS = Regex(
        """(?<![\p{L}\p{N}])(?:u+m+|e+r+m*)(?![\p{L}\p{N}])[,.]?""",
        RegexOption.IGNORE_CASE
    )
    private val STUTTER = Regex("""(?<![\p{L}\p{N}])(\p{L}+)(?:\s+\1)+(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
    private val LONE_I = Regex("""(?<![\p{L}\p{N}'’])i(?=[\s,.;:!?]|'|’|$)""")
    private val SPACES = Regex("""[ \t]+""")
    private val SPACE_BEFORE_PUNCT = Regex("""\s+([,.;:!?؟،])""")
    private val SENTENCE_START = Regex("""([.!?]\s+)(\p{Ll})""")

    /** [language] is the ISO code the user chose ("auto" when Whisper detected it). */
    fun polish(text: String, language: String = "auto"): String {
        if (text.isBlank()) {
            return text.trim()
        }
        val lines = text.split("\n").map { polishLine(it, language == "en") }
        return lines.joinToString("\n").trim()
    }

    private fun polishLine(line: String, english: Boolean): String {
        var s = line
        s = FILLERS.replace(s, " ")
        if (english) {
            s = ENGLISH_FILLERS.replace(s, " ")
            s = LONE_I.replace(s, "I")
        }
        s = STUTTER.replace(s) { it.groupValues[1] }
        s = SPACES.replace(s, " ")
        s = SPACE_BEFORE_PUNCT.replace(s) { it.groupValues[1] }
        s = s.replace(Regex("""^[,;:.\s]+"""), "").trim()
        if (s.isEmpty()) {
            return s
        }
        // capital letter at the start and after . ! ?
        s = s.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        s = SENTENCE_START.replace(s) { it.groupValues[1] + it.groupValues[2].uppercase() }
        // close the sentence
        val last = s.last()
        if (last.isLetterOrDigit()) {
            s += if (Character.UnicodeScript.of(last.code) in CJK) "。" else "."
        }
        return s
    }

    private val CJK = setOf(
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL
    )
}
