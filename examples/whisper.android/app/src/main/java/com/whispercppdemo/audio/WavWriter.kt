package com.whispercppdemo.audio

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/** Streams 16-bit mono PCM into a WAV file; the header sizes are patched when the file is closed. */
class WavWriter(file: File, private val sampleRate: Int = 16000) : Closeable {
    private val out = RandomAccessFile(file, "rw")
    private var dataBytes = 0L
    private var closed = false

    init {
        out.setLength(0)
        out.write(ByteArray(44))
    }

    val seconds: Float get() = dataBytes / (sampleRate * 2f)

    fun write(samples: ShortArray, count: Int) {
        val bytes = ByteArray(count * 2)
        for (i in 0 until count) {
            val v = samples[i].toInt()
            bytes[i * 2] = (v and 0xff).toByte()
            bytes[i * 2 + 1] = ((v shr 8) and 0xff).toByte()
        }
        out.write(bytes)
        dataBytes += bytes.size
    }

    override fun close() {
        if (closed) {
            return
        }
        closed = true
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt((36 + dataBytes).toInt()).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        header.putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        header.put("data".toByteArray()).putInt(dataBytes.toInt())
        out.seek(0)
        out.write(header.array())
        out.close()
    }
}
