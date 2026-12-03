package com.whispercppdemo.jobs

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.whispercppdemo.audio.AudioSources
import com.whispercppdemo.audio.ChunkSplitter
import com.whispercppdemo.data.AppDatabase
import com.whispercppdemo.data.AppSettings
import com.whispercppdemo.data.Kind
import com.whispercppdemo.data.Personalization
import com.whispercppdemo.data.Segment
import com.whispercppdemo.data.Transcript
import com.whispercppdemo.service.WorkService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.max

enum class JobStatus { COPYING, WAITING, RUNNING, DONE, FAILED }

/** One audio file going through transcription. All fields are Compose state so the Files tab updates live. */
class TranscriptionJob(
    val id: Long,
    val title: String,
    val kind: Kind,
    val sourceName: String,
    /** When set, the result replaces this history entry (re-transcription). */
    val replaceId: Long? = null,
    /** Move the audio next to the app data so it can be played from the history. */
    val keepAudio: Boolean = false
) {
    var status by mutableStateOf(JobStatus.WAITING)
    var progress by mutableStateOf(-1f)
    var error by mutableStateOf<String?>(null)
    var resultId by mutableStateOf<Long?>(null)
    var resultText by mutableStateOf("")
    var file: File? = null
}

/**
 * Sequential transcription queue used by shared files, the file picker, recordings and re-transcription.
 * Long audio is decoded and transcribed in chunks (a minute at a time, cut at silences), so a two-hour meeting needs
 * no more memory than a short clip.
 */
class JobQueue(
    private val app: Application,
    private val scope: CoroutineScope,
    private val engine: com.whispercppdemo.engine.WhisperEngine,
    private val db: AppDatabase,
    private val personalization: Personalization,
    private val settings: AppSettings
) {
    var jobs by mutableStateOf<List<TranscriptionJob>>(emptyList())
        private set

    /** Increments whenever a job finishes, so the History tab can refresh. */
    var finishedCounter by mutableStateOf(0)
        private set

    val active: Boolean
        get() = jobs.any { it.status == JobStatus.COPYING || it.status == JobStatus.WAITING || it.status == JobStatus.RUNNING }

    private val inboxDir = File(app.cacheDir, "inbox")
    private val audioDir = File(app.filesDir, "audio")
    private var nextId = 1L
    private var worker: Job? = null
    private var runner: Job? = null

    /** Copies shared / picked content into private storage right away (URI permissions can expire), then queues it. */
    fun enqueueUris(uris: List<Uri>) {
        WorkService.ensureRunning(app)
        for (uri in uris) {
            val name = displayName(uri)
            val job = TranscriptionJob(
                id = nextId++,
                title = name.substringBeforeLast('.', name),
                kind = Kind.FILE,
                sourceName = name,
                keepAudio = settings.keepAudio
            )
            job.status = JobStatus.COPYING
            add(job)
            scope.launch(Dispatchers.IO) {
                try {
                    inboxDir.mkdirs()
                    val target = File(inboxDir, System.currentTimeMillis().toString() + "_" + job.id + "_" + safeName(name))
                    val input = app.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open the shared file")
                    input.use { src -> target.outputStream().use { dst -> src.copyTo(dst) } }
                    job.file = target
                    job.status = JobStatus.WAITING
                    pump()
                } catch (e: Exception) {
                    job.error = e.localizedMessage ?: "Could not read the shared file"
                    job.status = JobStatus.FAILED
                }
            }
        }
    }

    /** Queues a file that is already in private storage (a recording, or a kept file being re-transcribed). */
    fun enqueueFile(file: File, title: String, kind: Kind, keepAudio: Boolean, replaceId: Long? = null) {
        WorkService.ensureRunning(app)
        val job = TranscriptionJob(nextId++, title, kind, file.name, replaceId, keepAudio)
        job.file = file
        job.status = JobStatus.WAITING
        add(job)
        pump()
    }

    fun retry(job: TranscriptionJob) {
        if (job.status == JobStatus.FAILED && job.file?.exists() == true) {
            job.error = null
            job.status = JobStatus.WAITING
            WorkService.ensureRunning(app)
            pump()
        }
    }

    fun cancelOrRemove(job: TranscriptionJob) {
        if (job.status == JobStatus.RUNNING) {
            runner?.cancel()
            return
        }
        if (job.status != JobStatus.DONE && !job.keepAudio) {
            job.file?.delete()
        }
        jobs = jobs.filter { it !== job }
    }

    fun clearFinished() {
        jobs = jobs.filter { it.status != JobStatus.DONE && it.status != JobStatus.FAILED }
    }

    fun notifyHistoryChanged() {
        finishedCounter++
    }

    private fun add(job: TranscriptionJob) {
        jobs = jobs + job
    }

    private fun pump() {
        if (worker?.isActive == true) {
            return
        }
        worker = scope.launch {
            while (true) {
                val next = jobs.firstOrNull { it.status == JobStatus.WAITING } ?: break
                runner = launch { process(next) }
                runner?.join()
            }
        }
    }

    private suspend fun process(job: TranscriptionJob) {
        job.status = JobStatus.RUNNING
        job.progress = -1f
        try {
            engine.ensureLoaded()?.let { throw IllegalStateException(it) }
            val context = engine.context ?: throw IllegalStateException("No model loaded")
            val file = job.file ?: throw IOException("The audio file is missing")
            val language = engine.effectiveLanguage()
            val translate = engine.effectiveTranslate()
            val model = engine.loadedModel ?: ""
            val prompt = personalization.prompt
            val rules = personalization.rules
            val segments = ArrayList<Segment>()
            var sourceDuration = 0L
            var processedMs = 0L

            withContext(Dispatchers.IO) { AudioSources.open(app, file) }.use { source ->
                sourceDuration = source.durationMs
                val splitter = ChunkSplitter(source)
                while (true) {
                    val chunk = withContext(Dispatchers.IO) { splitter.next() } ?: break
                    val offsetMs = chunk.offsetSamples * 1000L / ChunkSplitter.SAMPLE_RATE
                    for (seg in context.transcribeSegments(chunk.samples, language, translate, prompt)) {
                        val text = rules.apply(seg.text)
                        if (text.isNotEmpty()) {
                            segments.add(Segment(offsetMs + seg.startMs, offsetMs + seg.endMs, text))
                        }
                    }
                    processedMs = offsetMs + chunk.samples.size * 1000L / ChunkSplitter.SAMPLE_RATE
                    job.progress = if (sourceDuration > 0) (processedMs.toFloat() / sourceDuration).coerceIn(0f, 1f) else -1f
                    currentCoroutineContext().ensureActive()
                }
            }
            if (segments.isEmpty()) {
                throw IOException("No speech was recognised in this file")
            }
            val text = joinSegments(segments)
            val duration = max(sourceDuration, processedMs)
            val id = withContext(Dispatchers.IO) { save(job, file, text, segments, language, model, duration) }
            job.resultText = text
            job.resultId = id
            job.progress = 1f
            job.status = JobStatus.DONE
            finishedCounter++
        } catch (e: CancellationException) {
            job.error = "Cancelled"
            job.status = JobStatus.FAILED
            throw e
        } catch (e: Exception) {
            job.error = e.localizedMessage ?: "Transcription failed"
            job.status = JobStatus.FAILED
        }
    }

    private fun save(job: TranscriptionJob, file: File, text: String, segments: List<Segment>, language: String, model: String, duration: Long): Long {
        if (job.replaceId != null) {
            db.replaceResult(job.replaceId, text, segments, model, language, duration)
            return job.replaceId
        }
        var audioPath: String? = null
        if (job.keepAudio) {
            audioPath = if (file.parentFile == inboxDir) {
                audioDir.mkdirs()
                val kept = File(audioDir, file.name)
                if (file.renameTo(kept)) kept.absolutePath else file.absolutePath
            } else {
                file.absolutePath
            }
        } else if (file.parentFile == inboxDir) {
            file.delete()
        }
        return db.insertTranscript(
            Transcript(0, System.currentTimeMillis(), job.kind, job.title, job.sourceName, language, model, duration, text, segments, audioPath, false)
        )
    }

    private fun displayName(uri: Uri): String {
        try {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) {
                    return c.getString(0)
                }
            }
        } catch (e: Exception) {
            // fall through to the last path segment
        }
        return uri.lastPathSegment ?: "audio"
    }

    private fun safeName(name: String): String = name.replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(80)

    companion object {
        /** Segments become paragraphs: a pause of 4 s or more starts a new line. */
        fun joinSegments(segments: List<Segment>): String {
            val sb = StringBuilder()
            var previousEnd = -1L
            for (seg in segments) {
                if (sb.isNotEmpty()) {
                    sb.append(if (seg.startMs - previousEnd >= 4000) "\n" else " ")
                }
                sb.append(seg.text.trim())
                previousEnd = seg.endMs
            }
            return sb.toString()
        }
    }
}
