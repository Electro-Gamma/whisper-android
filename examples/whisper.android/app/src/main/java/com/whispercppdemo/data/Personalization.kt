package com.whispercppdemo.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.whispercppdemo.text.TextProcessor
import com.whispercppdemo.text.TextRules

/**
 * The user's dictionary and snippets, plus the compiled rules every transcription path uses
 * (live, files, meetings, voice keyboard). Compose-observable so the Dictation tab updates instantly.
 */
class Personalization(private val db: AppDatabase) {
    var dictionary by mutableStateOf<List<DictEntry>>(emptyList())
        private set
    var replacements by mutableStateOf<List<Replacement>>(emptyList())
        private set

    @Volatile var rules: TextRules = TextRules(emptyList(), emptyList())
        private set

    /** Vocabulary hint handed to Whisper (starred words first). */
    @Volatile var prompt: String = ""
        private set

    /** Must run off the main thread. */
    fun reload() {
        val words = db.dictionary()
        val snippets = db.replacements()
        dictionary = words
        replacements = snippets
        rules = TextRules(words, snippets)
        prompt = TextProcessor.buildPrompt(words)
    }

    fun addWord(word: String, soundsLike: List<String>, starred: Boolean = false, learned: Boolean = false) {
        db.upsertWord(word.trim(), soundsLike, starred, learned)
        reload()
    }

    fun setStarred(id: Long, starred: Boolean) {
        db.setWordStarred(id, starred)
        reload()
    }

    fun setSoundsLike(id: Long, soundsLike: List<String>) {
        db.setSoundsLike(id, soundsLike)
        reload()
    }

    fun deleteWord(id: Long) {
        db.deleteWord(id)
        reload()
    }

    fun addReplacement(trigger: String, text: String) {
        db.addReplacement(trigger.trim(), text)
        reload()
    }

    fun setReplacementEnabled(id: Long, enabled: Boolean) {
        db.setReplacementEnabled(id, enabled)
        reload()
    }

    fun deleteReplacement(id: Long) {
        db.deleteReplacement(id)
        reload()
    }
}
