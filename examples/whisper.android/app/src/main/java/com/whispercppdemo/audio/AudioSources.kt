package com.whispercppdemo.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Growable FIFO of floats (avoids copying the whole buffer for every decoded block). */
internal class FloatQueue {
    private var data = FloatArray(1 shl 16)
    private var head = 0
    private var tail = 0
    val size: Int get() = tail - head

    fun append(src: FloatArray, count: Int = src.size) {
        if (tail + count > data.size) {
            val needed = size + count
            val newData = FloatArray(maxOf(data.size * 2, needed))
            System.arraycopy(data, head, newData, 0, size)
            tail = size
            head = 0
            data = newData
        }
        System.arraycopy(src, 0, data, tail, count)
        tail += count
    }

    fun take(count: Int): FloatArray {
        val n = minOf(count, size)
        val out = data.copyOfRange(head, head + n)
        head += n
        if (head == tail) {
            head = 0
            tail = 0
        }
        return out
    }
}

/** Opens any audio (or video) file as 16 kHz mono floats. WAV is read directly; everything else uses MediaCodec. */
object AudioSources {
    fun open(context: Context, file: File): PcmSource {
        WavFileSource.tryOpen(file)?.let { return it }
        return MediaCodecSource(context, Uri.fromFile(file))
    }
}

/** 8/16-bit PCM WAV (the format the app's own recordings use), any sample rate, mono or stereo. */
class WavFileSource private constructor(
    private val file: RandomAccessFile,
    private val dataStart: Long,
    private val dataEnd: Long,
    private val channels: Int,
    private val bits: Int,
    sampleRate: Int
) : PcmSource, Closeable {
    private val resampler = Resampler(sampleRate)
    private val queue = FloatQueue()
    private var position = dataStart
    private val bytesPerFrame = channels * bits / 8

    override val durationMs: Long = (dataEnd - dataStart) / bytesPerFrame * 1000L / sampleRate

    override fun read(max: Int): FloatArray? {
        while (queue.size < max && position < dataEnd) {
            val frames = minOf(16384L, (dataEnd - position) / bytesPerFrame).toInt()
            if (frames <= 0) {
                position = dataEnd
                break
            }
            val bytes = ByteArray(frames * bytesPerFrame)
            file.seek(position)
            file.readFully(bytes)
            position += bytes.size
            val mono = FloatArray(frames)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            for (f in 0 until frames) {
                var sum = 0f
                for (ch in 0 until channels) {
                    sum += if (bits == 16) bb.short / 32768f else ((bb.get().toInt() and 0xff) - 128) / 128f
                }
                mono[f] = sum / channels
            }
            val out = resampler.push(mono, frames)
            queue.append(out)
        }
        return if (queue.size == 0) null else queue.take(max)
    }

    override fun close() {
        file.close()
    }

    companion object {
        /** Returns null when [f] is not a plain PCM WAV (the caller then falls back to MediaCodec). */
        fun tryOpen(f: File): WavFileSource? {
            val raf = RandomAccessFile(f, "r")
            try {
                if (raf.length() < 44) {
                    raf.close()
                    return null
                }
                val head = ByteArray(12)
                raf.readFully(head)
                if (String(head, 0, 4, Charsets.ISO_8859_1) != "RIFF" || String(head, 8, 4, Charsets.ISO_8859_1) != "WAVE") {
                    raf.close()
                    return null
                }
                var channels = 0
                var rate = 0
                var bits = 0
                var format = 0
                var pos = 12L
                while (pos + 8 <= raf.length()) {
                    raf.seek(pos)
                    val chunkHeader = ByteArray(8)
                    raf.readFully(chunkHeader)
                    val id = String(chunkHeader, 0, 4, Charsets.ISO_8859_1)
                    val size = ByteBuffer.wrap(chunkHeader, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
                    if (id == "fmt ") {
                        val fmt = ByteArray(16)
                        raf.readFully(fmt)
                        val bb = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                        format = bb.short.toInt()
                        channels = bb.short.toInt()
                        rate = bb.int
                        bb.int
                        bb.short
                        bits = bb.short.toInt()
                    } else if (id == "data") {
                        val start = pos + 8
                        // a streaming writer that was cut off may leave a bogus size: clamp to the real file length
                        val end = minOf(start + size, raf.length())
                        if (format == 1 && (bits == 16 || bits == 8) && channels in 1..2 && rate > 0) {
                            return WavFileSource(raf, start, end, channels, bits, rate)
                        }
                        raf.close()
                        return null
                    }
                    pos += 8 + size + (size and 1L)
                }
                raf.close()
                return null
            } catch (e: IOException) {
                raf.close()
                return null
            }
        }
    }
}

/** Decodes mp3, m4a/aac, ogg/opus (WhatsApp voice notes), amr, flac, 3gp, mp4 audio tracks... with the system codecs. */
class MediaCodecSource(context: Context, uri: Uri) : PcmSource, Closeable {
    private val extractor = MediaExtractor()
    private val codec: MediaCodec
    private val info = MediaCodec.BufferInfo()
    private val queue = FloatQueue()
    private var resampler: Resampler
    private var sampleRate: Int
    private var channels: Int
    private var pcmFloat = false
    private var inputDone = false
    private var outputDone = false
    private var stalled = 0

    override val durationMs: Long

    init {
        try {
            extractor.setDataSource(context, uri, null)
        } catch (e: Exception) {
            extractor.release()
            throw IOException("Cannot open this audio file (" + (e.localizedMessage ?: "unsupported") + ")")
        }
        var trackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                trackIndex = i
                format = f
                break
            }
        }
        if (trackIndex < 0 || format == null) {
            extractor.release()
            throw IOException("This file has no audio track")
        }
        extractor.selectTrack(trackIndex)
        durationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
        sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 16000
        channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
        resampler = Resampler(sampleRate)
        try {
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
        } catch (e: Exception) {
            extractor.release()
            throw IOException("This audio format is not supported on this phone (" + (e.localizedMessage ?: "codec error") + ")")
        }
    }

    override fun read(max: Int): FloatArray? {
        while (queue.size < max && !outputDone) {
            step()
        }
        return if (queue.size == 0) null else queue.take(max)
    }

    private fun step() {
        if (!inputDone) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) {
                val buffer = codec.getInputBuffer(index)!!
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) {
                    codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inputDone = true
                } else {
                    codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                    extractor.advance()
                }
            }
        }
        val out = codec.dequeueOutputBuffer(info, 10_000)
        when {
            out >= 0 -> {
                stalled = 0
                val buffer = codec.getOutputBuffer(out)
                if (buffer != null && info.size > 0) {
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    convert(buffer)
                }
                codec.releaseOutputBuffer(out, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    outputDone = true
                }
            }
            out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                val f = codec.outputFormat
                if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE) && f.getInteger(MediaFormat.KEY_SAMPLE_RATE) != sampleRate) {
                    sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    resampler = Resampler(sampleRate)
                }
                if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
                pcmFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                    f.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
            }
            else -> {
                // INFO_TRY_AGAIN_LATER: if the input is finished and nothing more arrives, stop instead of spinning
                if (inputDone && ++stalled > 300) {
                    outputDone = true
                }
            }
        }
    }

    private fun convert(buffer: ByteBuffer) {
        buffer.order(ByteOrder.nativeOrder())
        val ch = maxOf(1, channels)
        val mono: FloatArray
        if (pcmFloat) {
            val fb = buffer.asFloatBuffer()
            val frames = fb.remaining() / ch
            mono = FloatArray(frames)
            for (f in 0 until frames) {
                var sum = 0f
                for (c in 0 until ch) sum += fb.get()
                mono[f] = sum / ch
            }
        } else {
            val sb = buffer.asShortBuffer()
            val frames = sb.remaining() / ch
            mono = FloatArray(frames)
            for (f in 0 until frames) {
                var sum = 0f
                for (c in 0 until ch) sum += sb.get() / 32768f
                mono[f] = sum / ch
            }
        }
        queue.append(resampler.push(mono, mono.size))
    }

    override fun close() {
        try {
            codec.stop()
        } catch (e: Exception) {
            // already stopped
        }
        codec.release()
        extractor.release()
    }
}
