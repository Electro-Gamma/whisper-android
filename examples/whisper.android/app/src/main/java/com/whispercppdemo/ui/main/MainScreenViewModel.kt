package com.whispercppdemo.ui.main

import android.app.Application
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import android.content.Intent
import com.whispercppdemo.appGraph
import com.whispercppdemo.data.Kind
import com.whispercppdemo.data.Transcript
import com.whispercppdemo.live.LiveTranscriber
import com.whispercppdemo.media.decodeWaveFile
import com.whispercppdemo.models.ModelEntry
import com.whispercppdemo.models.ModelStorage
import com.whispercppdemo.monitor.MonitorSnapshot
import com.whispercppdemo.monitor.SystemMonitor
import com.whispercpp.whisper.WhisperCpuConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val LOG_TAG = "MainScreenViewModel"
private const val HISTORY_LENGTH = 60
private const val LEVEL_BARS = 48

/** Language code to display name. "auto" lets Whisper detect the language (multilingual models only). */
val LIVE_LANGUAGES = listOf(
    "auto" to "Auto-detect", "en" to "English", "ar" to "Arabic", "fr" to "French", "es" to "Spanish",
    "de" to "German", "it" to "Italian", "pt" to "Portuguese", "nl" to "Dutch", "tr" to "Turkish",
    "ru" to "Russian", "zh" to "Chinese", "ja" to "Japanese", "ko" to "Korean", "hi" to "Hindi"
)

object AppTab {
    const val LIVE = 0
    const val FILES = 1
    const val HISTORY = 2
    const val DICTATION = 3
    const val MODELS = 4
    const val MONITOR = 5
    const val LOG = 6
}

class MainScreenViewModel(private val application: Application) : ViewModel() {
    private val graph = application.appGraph
    private val engine = graph.engine
    private val settings = graph.settings
    private val systemMonitor = SystemMonitor(application)

    /** Selected tab; the share-to-transcribe flow switches it to the Files tab. */
    var currentTab by mutableStateOf(AppTab.LIVE)

    /** True while a one-off tool (benchmark / sample) runs. */
    private var toolBusy by mutableStateOf(false)
    var dataLog by mutableStateOf("")
        private set

    // ---- models (kept in Download/WhisperModels, not inside the APK) ----
    var hasStorageAccess by mutableStateOf(false)
        private set
    var models by mutableStateOf<List<ModelEntry>>(emptyList())
        private set
    val loadedModel: String? get() = engine.loadedModel
    val loadingModel: String? get() = engine.loadingModel
    var downloadingModel by mutableStateOf<String?>(null)
        private set
    var importingModel by mutableStateOf<String?>(null)
        private set
    /** 0f..1f for the running download/import, or a negative value when the size is unknown. */
    var downloadProgress by mutableStateOf(0f)
        private set
    val modelFileMb: Float get() = engine.modelFileMb
    val modelLoadRamMb: Float get() = engine.modelLoadRamMb

    // ---- live transcription ----
    var liveActive by mutableStateOf(false)
        private set
    var liveStopping by mutableStateOf(false)
        private set
    var liveLines by mutableStateOf<List<String>>(emptyList())
        private set
    var livePartial by mutableStateOf("")
        private set
    var liveLevels by mutableStateOf<List<Float>>(emptyList())
        private set
    var liveAudioSec by mutableStateOf(0f)
        private set
    var liveInferMs by mutableStateOf(0L)
        private set
    var language by mutableStateOf(settings.language)
        private set
    var translate by mutableStateOf(settings.translate)
        private set
    var speedBoost by mutableStateOf(settings.speedBoost)
        private set

    // ---- system monitor ----
    var stats by mutableStateOf<MonitorSnapshot?>(null)
        private set
    var cpuHistory by mutableStateOf<List<Float>>(emptyList())
        private set
    var ramHistory by mutableStateOf<List<Float>>(emptyList())
        private set
    var gpuName by mutableStateOf("")
        private set
    var systemInfo by mutableStateOf("")
        private set

    val whisperThreads: Int get() = WhisperCpuConfig.preferredThreadCount

    val isMultilingual: Boolean get() = engine.isMultilingual

    private val backgroundWork: Boolean
        get() = graph.jobs.active || graph.recorder.isRecording

    /** A model is loaded and nothing else (live mode, a file job, a recording, a tool) is using it. */
    val canTranscribe: Boolean
        get() = loadedModel != null && loadingModel == null && !toolBusy && !backgroundWork

    val canRunTools: Boolean
        get() = canTranscribe && !liveActive && !liveStopping

    val modelActionsEnabled: Boolean
        get() = loadingModel == null && importingModel == null && !liveActive && !liveStopping && !toolBusy && !backgroundWork

    /** Why live mode is unavailable even though a model is loaded (null when it is available). */
    val liveBlockedReason: String?
        get() = when {
            graph.recorder.isRecording -> "A recording is running"
            graph.jobs.active -> "Files are being transcribed"
            else -> null
        }

    private val samplesPath = File(application.filesDir, "samples")
    private var mediaPlayer: MediaPlayer? = null
    private var downloadJob: Job? = null
    private var transcriber: LiveTranscriber? = null
    private var autoLoadDone = false
    private var liveStartedAt = 0L
    private var linesAtStart = 0
    private var monitoring = true

    init {
        viewModelScope.launch {
            printSystemInfo()
            try {
                copyAssets()
            } catch (e: Exception) {
                Log.w(LOG_TAG, e)
                printMessage("${e.localizedMessage}\n")
            }
            refresh()
        }
        viewModelScope.launch(Dispatchers.Default) {
            gpuName = SystemMonitor.queryGpuName()
            while (true) {
                if (monitoring) {
                    val s = systemMonitor.sample()
                    stats = s
                    cpuHistory = (cpuHistory + s.cpuPercent).takeLast(HISTORY_LENGTH)
                    ramHistory = (ramHistory + s.rssMb).takeLast(HISTORY_LENGTH)
                }
                delay(1000)
            }
        }
    }

    private suspend fun printSystemInfo() {
        val info = com.whispercpp.whisper.WhisperContext.getSystemInfo()
        systemInfo = info
        printMessage(String.format("System Info: %s\n", info))
    }

    private suspend fun printMessage(msg: String) = withContext(Dispatchers.Main) {
        dataLog += msg
    }

    fun clearLog() {
        dataLog = ""
    }

    private suspend fun copyAssets() = withContext(Dispatchers.IO) {
        samplesPath.mkdirs()
        application.copyData("samples", samplesPath, ::printMessage)
    }

    /** The monitor only samples while the app is on screen. */
    fun setMonitoring(on: Boolean) {
        monitoring = on
    }

    /** Microphone capture is not allowed in the background, so live mode stops when the app is hidden. */
    fun onAppBackground() {
        if (liveActive && !liveStopping) {
            viewModelScope.launch {
                printMessage("Live transcription stopped: the app went to the background.\n")
            }
            stopLive()
        }
    }

    // ------------------------------------------------------------------ models

    /** Re-reads storage access and the model folder. Called at start, on resume and after downloads. */
    fun refresh() {
        hasStorageAccess = ModelStorage.hasAccess(application)
        models = if (hasStorageAccess) ModelStorage.listEntries() else emptyList()
        if (hasStorageAccess && !autoLoadDone) {
            autoLoadDone = true
            autoLoad()
        }
    }

    private fun autoLoad() {
        viewModelScope.launch {
            if (engine.context != null) {
                return@launch
            }
            if (models.none { it.installed }) {
                printMessage("No model found in Download/${ModelStorage.FOLDER_NAME}. Open the Models tab to download or import one (it is kept there for every future build).\n")
                return@launch
            }
            printMessage("Loading the last used model...\n")
            val error = engine.ensureLoaded()
            printMessage(if (error == null) "Loaded model ${engine.loadedModel}.\n" else "Could not load a model: $error\n")
        }
    }

    fun loadModel(fileName: String) {
        viewModelScope.launch {
            printMessage("Loading model $fileName...\n")
            val error = engine.load(fileName)
            printMessage(if (error == null) "Loaded model $fileName.\n" else "Could not load $fileName: $error\n")
            refresh()
        }
    }

    fun deleteModel(fileName: String) {
        if (fileName == loadedModel || !modelActionsEnabled) {
            return
        }
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { File(ModelStorage.modelsDir(), fileName).delete() }
            printMessage(if (deleted) "Deleted $fileName.\n" else "Could not delete $fileName.\n")
            if (settings.lastModel == fileName) {
                settings.lastModel = null
            }
            refresh()
        }
    }

    fun downloadModel(fileName: String) {
        if (downloadJob?.isActive == true || importingModel != null) {
            return
        }
        downloadJob = viewModelScope.launch {
            downloadingModel = fileName
            downloadProgress = 0f
            try {
                printMessage("Downloading $fileName to Download/${ModelStorage.FOLDER_NAME}...\n")
                downloadFile(fileName)
                printMessage("Downloaded $fileName.\n")
                refresh()
                if (engine.loadedModel == null && engine.loadingModel == null) {
                    loadModel(fileName)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(LOG_TAG, e)
                printMessage("Download failed: ${e.localizedMessage}\n")
            } finally {
                File(ModelStorage.modelsDir(), "$fileName.part").delete()
                downloadingModel = null
                refresh()
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    private suspend fun downloadFile(fileName: String) = withContext(Dispatchers.IO) {
        val dir = ModelStorage.modelsDir()
        dir.mkdirs()
        if (!dir.isDirectory) {
            throw IOException("Cannot create ${dir.absolutePath} - allow file access first")
        }
        val part = File(dir, "$fileName.part")
        val target = File(dir, fileName)
        val connection = URL(ModelStorage.DOWNLOAD_BASE_URL + fileName).openConnection() as HttpURLConnection
        connection.connectTimeout = 20000
        connection.readTimeout = 30000
        connection.setRequestProperty("User-Agent", "WhisperCppDemo")
        try {
            connection.connect()
            if (connection.responseCode != 200) {
                throw IOException("HTTP ${connection.responseCode} from ${connection.url.host}")
            }
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var done = 0L
                    var lastPercent = -1
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) {
                            break
                        }
                        ensureActive()
                        output.write(buffer, 0, n)
                        done += n
                        if (total > 0) {
                            val percent = (done * 100 / total).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                downloadProgress = percent / 100f
                            }
                        } else {
                            downloadProgress = -1f
                        }
                    }
                }
            }
            if (total > 0 && part.length() != total) {
                throw IOException("Incomplete download (${part.length()} of $total bytes)")
            }
            target.delete()
            if (!part.renameTo(target)) {
                throw IOException("Could not move the model to ${target.absolutePath}")
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Manual selection: copies a ggml model chosen with the system file picker into Download/WhisperModels and loads it. */
    fun importModel(uri: Uri) {
        if (!modelActionsEnabled || downloadJob?.isActive == true) {
            return
        }
        viewModelScope.launch {
            importingModel = "selected file"
            downloadProgress = 0f
            var imported: String? = null
            try {
                if (!hasStorageAccess) {
                    throw IOException("Allow file access first")
                }
                val fileName = copyIntoModelsFolder(uri)
                printMessage("Imported $fileName.\n")
                imported = fileName
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(LOG_TAG, e)
                printMessage("Import failed: ${e.localizedMessage}\n")
            } finally {
                importingModel = null
                refresh()
            }
            imported?.let { loadModel(it) }
        }
    }

    private fun safeModelName(name: String): String {
        var result = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (!result.startsWith("ggml-")) {
            result = "ggml-$result"
        }
        if (!result.endsWith(".bin")) {
            result += ".bin"
        }
        return result
    }

    private suspend fun copyIntoModelsFolder(uri: Uri): String = withContext(Dispatchers.IO) {
        val resolver = application.contentResolver
        var displayName: String? = null
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) {
                    displayName = cursor.getString(nameIndex)
                }
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
        val fileName = safeModelName(displayName ?: "imported-model.bin")
        importingModel = fileName

        val dir = ModelStorage.modelsDir()
        dir.mkdirs()
        if (!dir.isDirectory) {
            throw IOException("Cannot create ${dir.absolutePath}")
        }
        val target = File(dir, fileName)
        val part = File(dir, "$fileName.part")
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("Cannot open the selected file")
            input.use { stream ->
                val head = ByteArray(4)
                var got = 0
                while (got < 4) {
                    val n = stream.read(head, got, 4 - got)
                    if (n < 0) {
                        break
                    }
                    got += n
                }
                val magic = String(head, 0, got, Charsets.ISO_8859_1)
                if (magic != "lmgg" && magic != "GGUF") {
                    throw IOException("This does not look like a ggml Whisper model (expected a ggml-*.bin file)")
                }
                part.outputStream().use { output ->
                    output.write(head, 0, got)
                    val buffer = ByteArray(256 * 1024)
                    var done = got.toLong()
                    while (true) {
                        val n = stream.read(buffer)
                        if (n < 0) {
                            break
                        }
                        ensureActive()
                        output.write(buffer, 0, n)
                        done += n
                        downloadProgress = if (size > 0) (done.toFloat() / size).coerceIn(0f, 1f) else -1f
                    }
                }
            }
            if (size > 0 && part.length() != size) {
                throw IOException("Incomplete copy (${part.length()} of $size bytes)")
            }
            target.delete()
            if (!part.renameTo(target)) {
                throw IOException("Could not move the model to ${target.absolutePath}")
            }
        } finally {
            if (part.exists()) {
                part.delete()
            }
        }
        fileName
    }

    // ------------------------------------------------------------------ live transcription

    fun updateLanguage(code: String) {
        language = code
        settings.language = code
    }

    fun updateTranslate(on: Boolean) {
        translate = on
        settings.translate = on
    }

    fun updateSpeedBoost(on: Boolean) {
        speedBoost = on
        settings.speedBoost = on
    }

    fun clearLive() {
        if (!liveActive) {
            liveLines = emptyList()
            livePartial = ""
        }
    }

    fun startLive() {
        if (liveActive || liveStopping || engine.context == null || !canTranscribe || importingModel != null) {
            return
        }
        val session = LiveTranscriber(
            initialLines = liveLines,
            transcribe = { audio -> engine.transcribeLive(audio, graph.personalization.prompt) },
            onText = { lines, partial ->
                liveLines = lines
                livePartial = partial
            },
            onLevel = { level -> liveLevels = (liveLevels + level).takeLast(LEVEL_BARS) },
            onInference = { seconds, millis ->
                liveAudioSec = seconds
                liveInferMs = millis
            },
            onError = { message ->
                viewModelScope.launch { printMessage("Live: $message\n") }
                stopLive()
            },
            postProcess = { text -> graph.personalization.rules.apply(text) }
        )
        transcriber = session
        liveStartedAt = System.currentTimeMillis()
        linesAtStart = liveLines.size
        livePartial = ""
        liveActive = true
        session.start(viewModelScope)
    }

    fun stopLive() {
        val session = transcriber ?: return
        if (liveStopping) {
            return
        }
        viewModelScope.launch {
            liveStopping = true
            try {
                session.stop()
                saveLiveSession()
            } catch (e: Exception) {
                Log.w(LOG_TAG, e)
            } finally {
                transcriber = null
                liveActive = false
                liveStopping = false
                livePartial = ""
                liveLevels = emptyList()
            }
        }
    }

    /** Stores the lines recognised during the session that just ended in the history. */
    private suspend fun saveLiveSession() {
        val newLines = liveLines.drop(linesAtStart).filter { !it.startsWith("[sample] ") }
        if (!settings.autoSaveLive || newLines.isEmpty()) {
            return
        }
        val started = liveStartedAt
        val model = engine.loadedModel ?: ""
        val language = if (isMultilingual) language else "en"
        withContext(Dispatchers.IO) {
            graph.db.insertTranscript(
                Transcript(
                    0, started, Kind.LIVE,
                    "Live " + SimpleDateFormat("d MMM yyyy HH:mm", Locale.getDefault()).format(Date(started)),
                    "", language, model, System.currentTimeMillis() - started,
                    newLines.joinToString("\n"), emptyList(), null, false
                )
            )
        }
        graph.jobs.notifyHistoryChanged()
    }

    // ------------------------------------------------------------------ share-to-transcribe

    /** Handles ACTION_SEND / ACTION_SEND_MULTIPLE: queues every shared audio file and shows the Files tab. */
    fun handleIncoming(intent: Intent?): Boolean {
        if (intent == null) {
            return false
        }
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) {
            return false
        }
        val uris = LinkedHashSet<Uri>()
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let { uris.add(it) }
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let { uris.addAll(it) }
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.add(it) }
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.addAll(it) }
        }
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { uris.add(it) }
            }
        }
        if (uris.isEmpty()) {
            return false
        }
        currentTab = AppTab.FILES
        graph.jobs.enqueueUris(uris.toList())
        return true
    }

    // ------------------------------------------------------------------ one-shot tools

    fun benchmark() = viewModelScope.launch {
        runBenchmark(6)
    }

    fun transcribeSample() = viewModelScope.launch {
        val text = transcribeAudio(getFirstSample())
        if (!text.isNullOrBlank()) {
            liveLines = liveLines + ("[sample] " + text.trim())
        }
    }

    private suspend fun runBenchmark(nthreads: Int) {
        if (!canRunTools) {
            return
        }

        toolBusy = true
        try {
            printMessage("Running benchmark. This will take minutes...\n")
            engine.context?.benchMemory(nthreads)?.let { printMessage(it) }
            printMessage("\n")
            engine.context?.benchGgmlMulMat(nthreads)?.let { printMessage(it) }
        } finally {
            toolBusy = false
        }
    }

    private suspend fun getFirstSample(): File = withContext(Dispatchers.IO) {
        samplesPath.listFiles()!!.first()
    }

    private suspend fun readAudioSamples(file: File): FloatArray = withContext(Dispatchers.IO) {
        stopPlayback()
        startPlayback(file)
        return@withContext decodeWaveFile(file)
    }

    private suspend fun stopPlayback() = withContext(Dispatchers.Main) {
        mediaPlayer?.stop()
        mediaPlayer?.release()
        mediaPlayer = null
    }

    private suspend fun startPlayback(file: File) = withContext(Dispatchers.Main) {
        mediaPlayer = MediaPlayer.create(application, file.absolutePath.toUri())
        mediaPlayer?.start()
    }

    private suspend fun transcribeAudio(file: File): String? {
        if (!canRunTools) {
            return null
        }

        toolBusy = true

        var result: String? = null
        try {
            printMessage("Reading wave samples... ")
            val data = readAudioSamples(file)
            printMessage("${data.size / (16000 / 1000)} ms\n")
            printMessage("Transcribing data...\n")
            val start = System.currentTimeMillis()
            val text = engine.context?.transcribeData(data, false)
            val elapsed = System.currentTimeMillis() - start
            printMessage("Done ($elapsed ms): \n$text\n")
            result = text
        } catch (e: Exception) {
            Log.w(LOG_TAG, e)
            printMessage("${e.localizedMessage}\n")
        }

        toolBusy = false
        return result
    }

    override fun onCleared() {
        // The model stays loaded: it belongs to the app (background jobs and the voice keyboard use it too).
        transcriber?.abort()
        kotlinx.coroutines.runBlocking { stopPlayback() }
    }

    companion object {
        fun factory() = viewModelFactory {
            initializer {
                val application =
                    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                MainScreenViewModel(application)
            }
        }
    }
}

private suspend fun Context.copyData(
    assetDirName: String,
    destDir: File,
    printMessage: suspend (String) -> Unit
) = withContext(Dispatchers.IO) {
    assets.list(assetDirName)?.forEach { name ->
        val assetPath = "$assetDirName/$name"
        Log.v(LOG_TAG, "Processing $assetPath...")
        val destination = File(destDir, name)
        Log.v(LOG_TAG, "Copying $assetPath to $destination...")
        printMessage("Copying $name...\n")
        assets.open(assetPath).use { input ->
            destination.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        Log.v(LOG_TAG, "Copied $assetPath to $destination")
    }
}
