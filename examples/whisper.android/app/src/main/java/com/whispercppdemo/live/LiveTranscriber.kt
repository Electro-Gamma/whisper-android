package com.whispercppdemo.live

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Real-time speech to text.
 *
 * The microphone is read in 100 ms chunks. A simple voice-activity detector (energy above an adaptive noise floor)
 * decides when an utterance starts and ends. While somebody speaks, the audio of the current utterance is
 * re-transcribed every ~1.5 s and reported as a *partial* result; after ~0.9 s of silence (or 20 s of speech) the
 * utterance is transcribed one last time and becomes a *committed* line.
 *
 * [transcribe] receives 16 kHz mono float audio and returns text; it is expected to serialise access to the model.
 * Callbacks arrive on background threads.
 */
class LiveTranscriber(
    initialLines: List<String>,
    private val transcribe: suspend (FloatArray) -> String,
    private val onText: (List<String>, String) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onInference: (Float, Long) -> Unit,
    private val onError: (String) -> Unit,
    /** Applied to every recognised text (dictionary and snippet rules). */
    private val postProcess: (String) -> String = { it }
) {
    companion object {
        const val SAMPLE_RATE = 16000
        private const val CHUNK = 1600                       // 100 ms
        private const val CHUNK_MS = 100
        private const val PRE_ROLL_CHUNKS = 4                // keep 400 ms before the first loud chunk
        private const val STEP_SAMPLES = 24000               // 1.5 s of new speech between partial updates
        private const val MIN_SAMPLES = 12000                // do not transcribe less than 0.75 s
        private const val END_SILENCE_MS = 900
        private const val MAX_SEGMENT = 20 * SAMPLE_RATE     // force a commit after 20 s of continuous speech
        private const val CAPACITY = 40 * SAMPLE_RATE
        private const val MIN_MODEL_INPUT = 17600            // whisper wants >= 1 s; pad short clips to 1.1 s
        private const val REUSE_PARTIAL_SAMPLES = 8000       // if <= 0.5 s is not covered by the last partial, reuse it

        private val NON_SPEECH_TAGS = Regex("""\[[^\]]*\]|\([^)]*\)|\*[^*]*\*""")
        private val SPACES = Regex("""\s+""")

        fun clean(text: String): String =
            text.replace(NON_SPEECH_TAGS, " ").replace(SPACES, " ").trim()
    }

    private val lock = Any()
    private val committed = ArrayList<String>(initialLines)
    private var partial = ""

    private val segment = FloatArray(CAPACITY)
    private var segLen = 0
    private var inSpeech = false
    private var silentMs = 0
    private var lastInferLen = 0
    private var noise = 0f
    private val preRoll = ArrayDeque<FloatArray>()

    private var job: Job? = null

    val isRunning: Boolean get() = job?.isActive == true

    @SuppressLint("MissingPermission") // the UI asks for RECORD_AUDIO before calling start()
    fun start(scope: CoroutineScope) {
        if (isRunning) {
            return
        }
        job = scope.launch(Dispatchers.IO) {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuffer <= 0) {
                onError("The microphone is not available on this device.")
                return@launch
            }
            val record = AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, max(minBuffer, CHUNK * 2 * 4)
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                onError("Could not open the microphone (is another app using it?).")
                return@launch
            }
            val inference = launch(Dispatchers.Default) { inferenceLoop() }
            try {
                record.startRecording()
                val shorts = ShortArray(CHUNK)
                var filled = 0
                while (isActive) {
                    val n = record.read(shorts, filled, CHUNK - filled)
                    if (n < 0) {
                        onError("Microphone error ($n).")
                        break
                    }
                    filled += n
                    if (filled < CHUNK) {
                        continue
                    }
                    filled = 0
                    val chunk = FloatArray(CHUNK) { i -> shorts[i] / 32768f }
                    processChunk(chunk)
                }
            } finally {
                try {
                    record.stop()
                } catch (e: IllegalStateException) {
                    // not started
                }
                record.release()
                inference.cancel()
            }
        }
    }

    /** Stops immediately without transcribing the rest (used when the screen is being destroyed). */
    fun abort() {
        job?.cancel()
        job = null
    }

    /** Stops listening and commits whatever has been heard so far. */
    suspend fun stop() {
        job?.cancelAndJoin()
        job = null
        finishRemaining()
    }

    private fun appendLocked(chunk: FloatArray) {
        if (segLen + chunk.size <= CAPACITY) {
            System.arraycopy(chunk, 0, segment, segLen, chunk.size)
            segLen += chunk.size
        }
    }

    private fun processChunk(chunk: FloatArray) {
        var sum = 0f
        for (v in chunk) {
            sum += v * v
        }
        val rms = sqrt(sum / chunk.size)
        onLevel(min(1f, rms * 10f))
        val speech = rms > max(0.01f, noise * 2.5f)
        synchronized(lock) {
            if (!speech) {
                noise = min(0.03f, if (noise == 0f) rms else noise * 0.95f + rms * 0.05f)
            }
            if (inSpeech) {
                appendLocked(chunk)
                silentMs = if (speech) 0 else silentMs + CHUNK_MS
            } else if (speech) {
                inSpeech = true
                silentMs = 0
                lastInferLen = 0
                for (c in preRoll) {
                    appendLocked(c)
                }
                preRoll.clear()
                appendLocked(chunk)
            } else {
                preRoll.addLast(chunk)
                if (preRoll.size > PRE_ROLL_CHUNKS) {
                    preRoll.removeFirst()
                }
            }
        }
    }

    private class Work(val audio: FloatArray, val isFinal: Boolean, val reusePartial: Boolean)

    /** Decides, under the lock, whether there is something to transcribe right now. */
    private fun nextWork(): Work? = synchronized(lock) {
        if (!inSpeech) {
            null
        } else if (silentMs >= END_SILENCE_MS || segLen >= MAX_SEGMENT) {
            takeFinalLocked()
        } else if (segLen >= MIN_SAMPLES && segLen - lastInferLen >= STEP_SAMPLES) {
            lastInferLen = segLen
            Work(segment.copyOf(segLen), false, false)
        } else {
            null
        }
    }

    private fun takeFinalLocked(): Work {
        val speechLen = max(0, segLen - (silentMs / CHUNK_MS) * CHUNK)
        val reuse = partial.isNotEmpty() && speechLen - lastInferLen <= REUSE_PARTIAL_SAMPLES
        val work = Work(segment.copyOf(segLen), true, reuse)
        segLen = 0
        inSpeech = false
        silentMs = 0
        lastInferLen = 0
        return work
    }

    private suspend fun inferenceLoop() {
        while (true) {
            delay(120)
            val work = nextWork() ?: continue
            process(work)
        }
    }

    private suspend fun process(work: Work) {
        if (work.isFinal && work.reusePartial) {
            commit(synchronized(lock) { partial })
            return
        }
        if (work.audio.size < MIN_SAMPLES / 2) {
            if (work.isFinal) {
                commit("")
            }
            return
        }
        val input = if (work.audio.size < MIN_MODEL_INPUT) work.audio.copyOf(MIN_MODEL_INPUT) else work.audio
        val started = SystemClock.elapsedRealtime()
        val text = try {
            postProcess(clean(transcribe(input)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e.localizedMessage ?: "Transcription failed")
            ""
        }
        onInference(work.audio.size / SAMPLE_RATE.toFloat(), SystemClock.elapsedRealtime() - started)
        if (work.isFinal) {
            commit(text)
        } else {
            val snapshot: List<String>
            synchronized(lock) {
                partial = text
                snapshot = ArrayList(committed)
            }
            onText(snapshot, text)
        }
    }

    private fun commit(text: String) {
        val snapshot: List<String>
        synchronized(lock) {
            val line = clean(text)
            if (line.isNotEmpty()) {
                committed.add(line)
            }
            partial = ""
            snapshot = ArrayList(committed)
        }
        onText(snapshot, "")
    }

    private suspend fun finishRemaining() {
        val work = synchronized(lock) { if (inSpeech) takeFinalLocked() else null }
        if (work != null) {
            process(work)
        } else {
            val hasPartial = synchronized(lock) { partial.isNotEmpty() }
            if (hasPartial) {
                commit(synchronized(lock) { partial })
            }
        }
    }
}
