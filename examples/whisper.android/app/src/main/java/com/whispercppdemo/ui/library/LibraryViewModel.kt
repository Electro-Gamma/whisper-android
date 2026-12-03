package com.whispercppdemo.ui.library

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.whispercppdemo.appGraph
import com.whispercppdemo.data.Kind
import com.whispercppdemo.data.Transcript
import com.whispercppdemo.data.TranscriptSummary
import com.whispercppdemo.export.ExportFormat
import com.whispercppdemo.export.ExportMeta
import com.whispercppdemo.export.Exporter
import com.whispercppdemo.overlay.DictationAccessibilityService
import com.whispercppdemo.overlay.DictationProfile
import com.whispercppdemo.overlay.OverlayService
import com.whispercppdemo.text.Correction
import com.whispercppdemo.text.TextProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val LOG_TAG = "LibraryViewModel"

/** State and actions for Files (record / import / queue), History, and Dictation (floating mic, dictionary, snippets). */
class LibraryViewModel(private val application: Application) : ViewModel() {
    private val graph = application.appGraph
    private val db = graph.db

    val jobs get() = graph.jobs
    val recorder get() = graph.recorder
    val personalization get() = graph.personalization

    /** One-line message shown at the top of the tab (saved, exported, errors). */
    var notice by mutableStateOf<String?>(null)

    // ---- settings mirrored for the UI ----
    var keepAudio by mutableStateOf(graph.settings.keepAudio)
        private set
    var autoSaveLive by mutableStateOf(graph.settings.autoSaveLive)
        private set

    fun updateKeepAudio(on: Boolean) {
        keepAudio = on
        graph.settings.keepAudio = on
    }

    fun updateAutoSaveLive(on: Boolean) {
        autoSaveLive = on
        graph.settings.autoSaveLive = on
    }

    // ---- recording ----
    var recordKind by mutableStateOf(Kind.NOTE)

    fun startRecording() {
        notice = recorder.start(recordKind)
    }

    fun stopRecording() {
        recorder.stop()
    }

    fun addFiles(uris: List<Uri>) {
        if (uris.isNotEmpty()) {
            jobs.enqueueUris(uris)
        }
    }

    // ---- history ----
    var history by mutableStateOf<List<TranscriptSummary>>(emptyList())
        private set
    var query by mutableStateOf("")
    var kindFilter by mutableStateOf<Kind?>(null)
    var selected by mutableStateOf<Transcript?>(null)
        private set
    var editing by mutableStateOf(false)
    var pendingCorrections by mutableStateOf<List<Correction>>(emptyList())
        private set

    fun refreshHistory() {
        val q = query
        val kind = kindFilter
        viewModelScope.launch {
            history = withContext(Dispatchers.IO) { db.search(q, kind, 500) }
        }
    }

    fun open(id: Long) {
        viewModelScope.launch {
            selected = withContext(Dispatchers.IO) { db.getTranscript(id) }
            editing = false
        }
    }

    /** Re-reads the open transcript (after a re-transcription replaced its text). */
    fun reloadSelected() {
        val id = selected?.id ?: return
        viewModelScope.launch {
            val fresh = withContext(Dispatchers.IO) { db.getTranscript(id) }
            if (fresh != null && !editing) {
                selected = fresh
            }
        }
    }

    fun close() {
        stopPlayback()
        selected = null
        editing = false
        refreshHistory()
    }

    fun rename(title: String) {
        val t = selected ?: return
        val clean = title.trim()
        if (clean.isEmpty()) {
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.updateTitle(t.id, clean) }
            selected = t.copy(title = clean)
            refreshHistory()
        }
    }

    fun deleteSelected() {
        val t = selected ?: return
        stopPlayback()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                t.audioPath?.let { deleteAppFile(it) }
                db.deleteTranscript(t.id)
            }
            selected = null
            editing = false
            notice = "Deleted \"" + t.title + "\""
            refreshHistory()
        }
    }

    fun deleteAudio() {
        val t = selected ?: return
        stopPlayback()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                t.audioPath?.let { deleteAppFile(it) }
                db.setAudioPath(t.id, null)
            }
            selected = t.copy(audioPath = null)
            notice = "Audio deleted, the transcript is kept"
            refreshHistory()
        }
    }

    /** Only files inside the app's own storage are ever deleted. */
    private fun deleteAppFile(path: String) {
        val f = File(path)
        val inApp = f.absolutePath.startsWith(application.filesDir.absolutePath) || f.absolutePath.startsWith(application.cacheDir.absolutePath)
        if (inApp) {
            f.delete()
        }
    }

    /** Saves the edited text; corrections you made (1-4 words replaced) are offered for the dictionary. */
    fun saveEdit(newText: String) {
        val t = selected ?: return
        val text = newText.trim()
        if (text.isEmpty() || text == t.text) {
            editing = false
            return
        }
        val corrections = TextProcessor.learn(t.text, text)
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.updateText(t.id, text, t.segments) }
            selected = t.copy(text = text, edited = true)
            editing = false
            pendingCorrections = corrections
            notice = "Saved"
            refreshHistory()
        }
    }

    fun dismissCorrections() {
        pendingCorrections = emptyList()
    }

    /** Adds the chosen corrections to the dictionary as "word (sounds like: what the model wrote)". */
    fun learnCorrections(chosen: List<Correction>) {
        pendingCorrections = emptyList()
        if (chosen.isEmpty()) {
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            for (c in chosen) {
                personalization.addWord(c.to, listOf(c.from), learned = true)
            }
            withContext(Dispatchers.Main) { notice = "Added " + chosen.size + " to your dictionary" }
        }
    }

    fun retranscribe() {
        val t = selected ?: return
        val path = t.audioPath
        if (path == null || !File(path).exists()) {
            notice = "The audio is no longer stored, so it cannot be transcribed again"
            return
        }
        jobs.enqueueFile(File(path), t.title, t.kind, keepAudio = true, replaceId = t.id)
        notice = "Transcribing again with the current model and dictionary. See the Files tab."
    }

    // ---- export ----
    private fun metaOf(t: Transcript) = ExportMeta(t.title, t.createdAt, t.kind.label, t.model, t.language, t.durationMs, t.source)

    fun exportText(format: ExportFormat): String? {
        val t = selected ?: return null
        return Exporter.build(format, metaOf(t), t.text, t.segments)
    }

    fun writeExport(uri: Uri, content: String) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    application.contentResolver.openOutputStream(uri, "wt")?.use { it.write(content.toByteArray(Charsets.UTF_8)) } != null
                } catch (e: Exception) {
                    Log.w(LOG_TAG, e)
                    false
                }
            }
            notice = if (ok) "Exported" else "Could not write the file"
        }
    }

    /** Every transcript as one JSON file (a backup of the whole history). */
    fun exportAllJson(uri: Uri) {
        viewModelScope.launch {
            val json = withContext(Dispatchers.IO) {
                db.allTranscripts().joinToString(",\n", "[\n", "\n]\n") { Exporter.toJson(metaOf(it), it.text, it.segments).trim() }
            }
            writeExport(uri, json)
        }
    }

    // ---- audio playback (stored recordings) ----
    private var player: MediaPlayer? = null
    private var progressJob: Job? = null
    var isPlaying by mutableStateOf(false)
        private set
    var playPositionMs by mutableStateOf(0L)
        private set

    fun play(fromMs: Long) {
        val path = selected?.audioPath ?: return
        stopPlayback()
        try {
            val p = MediaPlayer()
            p.setDataSource(path)
            p.prepare()
            p.seekTo(fromMs.toInt())
            p.setOnCompletionListener { stopPlayback() }
            p.start()
            player = p
            isPlaying = true
            progressJob = viewModelScope.launch {
                while (isActive) {
                    playPositionMs = player?.currentPosition?.toLong() ?: 0L
                    delay(250)
                }
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, e)
            notice = "Cannot play this audio"
            stopPlayback()
        }
    }

    fun stopPlayback() {
        progressJob?.cancel()
        progressJob = null
        try {
            player?.stop()
        } catch (e: IllegalStateException) {
            // not prepared
        }
        player?.release()
        player = null
        isPlaying = false
    }

    // ---- dictionary and snippets ----
    fun addWord(word: String, soundsLike: String, starred: Boolean) {
        if (word.isBlank()) {
            return
        }
        val spellings = soundsLike.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        viewModelScope.launch(Dispatchers.IO) { personalization.addWord(word, spellings, starred) }
    }

    fun setStarred(id: Long, starred: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { personalization.setStarred(id, starred) }
    }

    fun setSoundsLike(id: Long, soundsLike: String) {
        val spellings = soundsLike.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        viewModelScope.launch(Dispatchers.IO) { personalization.setSoundsLike(id, spellings) }
    }

    fun deleteWord(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { personalization.deleteWord(id) }
    }

    fun addReplacement(trigger: String, text: String) {
        if (trigger.isBlank() || text.isEmpty()) {
            return
        }
        viewModelScope.launch(Dispatchers.IO) { personalization.addReplacement(trigger, text) }
    }

    fun setReplacementEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { personalization.setReplacementEnabled(id, enabled) }
    }

    fun deleteReplacement(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { personalization.deleteReplacement(id) }
    }

    // ---- floating mic ----
    var overlayPermission by mutableStateOf(false)
        private set
    var accessibilityOn by mutableStateOf(false)
        private set
    var overlayShown by mutableStateOf(false)
        private set
    var overlayEnabled by mutableStateOf(graph.settings.overlayEnabled)
        private set
    var overlayLanguages by mutableStateOf(graph.settings.overlayLanguages)
        private set
    var overlayTranslateRow by mutableStateOf(graph.settings.overlayTranslateRow)
        private set
    var overlayPolish by mutableStateOf(graph.settings.overlayPolish)
        private set

    fun refreshOverlayState() {
        overlayPermission = Settings.canDrawOverlays(application)
        val enabledServices = Settings.Secure.getString(application.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        accessibilityOn = DictationAccessibilityService.instance != null ||
            enabledServices.contains(application.packageName + "/" + DictationAccessibilityService::class.java.name)
        overlayEnabled = graph.settings.overlayEnabled
        overlayShown = OverlayService.running
    }

    /** Switch on the dictation bubble (needs the "display over other apps" permission and the microphone). */
    fun setOverlay(on: Boolean) {
        graph.settings.overlayEnabled = on
        overlayEnabled = on
        if (on) {
            OverlayService.start(application)
        } else {
            OverlayService.stop(application)
        }
        viewModelScope.launch {
            delay(400)
            overlayShown = OverlayService.running
        }
    }

    fun setOverlayLanguage(code: String, on: Boolean) {
        val current = overlayLanguages.toMutableList()
        if (on && code !in current && current.size < DictationProfile.MAX_LANGUAGES) {
            current.add(code)
        } else if (!on) {
            current.remove(code)
        }
        overlayLanguages = current
        graph.settings.overlayLanguages = current
    }

    fun updateOverlayTranslateRow(on: Boolean) {
        overlayTranslateRow = on
        graph.settings.overlayTranslateRow = on
    }

    fun updateOverlayPolish(on: Boolean) {
        overlayPolish = on
        graph.settings.overlayPolish = on
    }

    fun overlayPermissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + application.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun accessibilitySettingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun appInfoIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + application.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override fun onCleared() {
        stopPlayback()
    }

    companion object {
        fun factory() = viewModelFactory {
            initializer {
                val application =
                    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                LibraryViewModel(application)
            }
        }
    }
}
