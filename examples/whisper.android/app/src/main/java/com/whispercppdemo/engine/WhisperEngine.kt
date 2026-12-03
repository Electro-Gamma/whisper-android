package com.whispercppdemo.engine

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.whispercpp.whisper.WhisperContext
import com.whispercppdemo.data.AppSettings
import com.whispercppdemo.models.ModelStorage
import com.whispercppdemo.monitor.SystemMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * The single loaded Whisper model for the whole app. It outlives the screen, so background jobs, recordings and the
 * floating mic use the same model the main screen loaded (no second copy in RAM).
 */
class WhisperEngine(private val app: Application, private val settings: AppSettings) {
    @Volatile var context: WhisperContext? = null
        private set

    var loadedModel by mutableStateOf<String?>(null)
        private set
    var loadingModel by mutableStateOf<String?>(null)
        private set
    var modelFileMb by mutableStateOf(0f)
        private set
    var modelLoadRamMb by mutableStateOf(0f)
        private set

    private val lock = Mutex()
    private val monitor = SystemMonitor(app)

    val isMultilingual: Boolean get() = loadedModel?.let { !it.contains(".en") } ?: true

    /** English-only models always decode as English; multilingual models use the chosen language ("auto" = detect). */
    fun effectiveLanguage(): String = if (isMultilingual) settings.language else "en"

    fun effectiveTranslate(): Boolean = settings.translate && isMultilingual

    /** One real-time pass over [audio] (16 kHz mono). [prompt] is the vocabulary hint. */
    suspend fun transcribeLive(
        audio: FloatArray,
        prompt: String,
        languageOverride: String? = null,
        translateOverride: Boolean? = null
    ): String {
        val loaded = context ?: return ""
        val seconds = audio.size / 16000f
        // Shorter encoder context = much faster: 50 units per second of audio + 2 s margin; 0 = the full 30 s window.
        val audioCtx = if (settings.speedBoost) {
            val wanted = (seconds * 50f).toInt() + 100
            if (wanted >= 1500) 0 else max(wanted, 300)
        } else {
            0
        }
        // The floating mic passes its own language / translate choice; English-only models ignore both.
        val language = if (!isMultilingual) "en" else (languageOverride ?: settings.language)
        val translate = isMultilingual && (translateOverride ?: settings.translate)
        return loaded.transcribeLive(audio, language, translate, audioCtx, prompt)
    }

    /** Returns an error message, or null when [fileName] is now loaded. */
    suspend fun load(fileName: String): String? = lock.withLock {
        val file = File(ModelStorage.modelsDir(), fileName)
        if (!file.isFile) {
            return@withLock "Model file not found: ${file.absolutePath}"
        }
        if (fileName == loadedModel && context != null) {
            return@withLock null
        }
        loadingModel = fileName
        try {
            val old = context
            context = null
            loadedModel = null
            old?.release()
            val ramBefore = withContext(Dispatchers.IO) { monitor.readRssMb() }
            val loaded = withContext(Dispatchers.IO) { WhisperContext.createContextFromFile(file.absolutePath) }
            val ramAfter = withContext(Dispatchers.IO) { monitor.readRssMb() }
            context = loaded
            loadedModel = fileName
            modelFileMb = file.length() / 1048576f
            modelLoadRamMb = max(0f, ramAfter - ramBefore)
            settings.lastModel = fileName
            null
        } catch (e: Exception) {
            e.localizedMessage ?: "Could not load $fileName"
        } finally {
            loadingModel = null
        }
    }

    /** Loads the last used model (or the first installed one) if nothing is loaded. Returns an error or null. */
    suspend fun ensureLoaded(): String? {
        if (context != null) {
            return null
        }
        if (!ModelStorage.hasAccess(app)) {
            return "Allow file access in the Models tab so the app can read your models."
        }
        val installed = ModelStorage.listEntries().filter { it.installed }
        if (installed.isEmpty()) {
            return "No model installed. Download one in the Models tab first."
        }
        val last = settings.lastModel
        val pick = installed.firstOrNull { it.fileName == last } ?: installed.first()
        return load(pick.fileName)
    }
}
