package com.whispercppdemo.record

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.whispercppdemo.audio.WavWriter
import com.whispercppdemo.data.Kind
import com.whispercppdemo.jobs.JobQueue
import com.whispercppdemo.service.WorkService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Records voice notes and meetings to 16 kHz WAV files (a foreground service keeps it running with the screen off),
 * then hands the file to the transcription queue.
 */
class RecordingController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val jobs: JobQueue
) {
    var isRecording by mutableStateOf(false)
        private set
    var elapsedMs by mutableStateOf(0L)
        private set
    var level by mutableStateOf(0f)
        private set
    var kind by mutableStateOf(Kind.NOTE)
        private set

    @Volatile private var stopRequested = false

    /** Returns an error message, or null when recording started. */
    @SuppressLint("MissingPermission") // checked just below
    fun start(recordKind: Kind): String? {
        if (isRecording) {
            return null
        }
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return "Allow the microphone first."
        }
        val dir = File(app.filesDir, "recordings")
        dir.mkdirs()
        val now = Date()
        val file = File(dir, recordKind.name.lowercase() + "_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(now) + ".wav")
        val title = recordKind.label + " " + SimpleDateFormat("d MMM yyyy HH:mm", Locale.getDefault()).format(now)

        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) {
            return "The microphone is not available."
        }
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, minBuffer * 4
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return "Could not open the microphone (is another app using it?)."
        }
        kind = recordKind
        elapsedMs = 0L
        level = 0f
        stopRequested = false
        isRecording = true
        WorkService.ensureRunning(app)
        scope.launch(Dispatchers.IO) { run(record, file, title, recordKind) }
        return null
    }

    fun stop() {
        stopRequested = true
    }

    private fun run(record: AudioRecord, file: File, title: String, recordKind: Kind) {
        var seconds = 0f
        try {
            WavWriter(file, SAMPLE_RATE).use { writer ->
                record.startRecording()
                val buffer = ShortArray(SAMPLE_RATE / 10)
                while (!stopRequested) {
                    val n = record.read(buffer, 0, buffer.size)
                    if (n < 0) {
                        break
                    }
                    if (n == 0) {
                        continue
                    }
                    writer.write(buffer, n)
                    var sum = 0.0
                    for (i in 0 until n) {
                        val v = buffer[i] / 32768.0
                        sum += v * v
                    }
                    level = min(1f, sqrt(sum / n).toFloat() * 10f)
                    seconds = writer.seconds
                    elapsedMs = (seconds * 1000).toLong()
                }
            }
        } catch (e: Exception) {
            // keep whatever was written so far
        } finally {
            try {
                record.stop()
            } catch (e: IllegalStateException) {
                // not started
            }
            record.release()
            isRecording = false
            level = 0f
        }
        if (seconds >= 1f) {
            jobs.enqueueFile(file, title, recordKind, keepAudio = true)
        } else {
            file.delete()
        }
    }

    companion object {
        const val SAMPLE_RATE = 16000
    }
}
