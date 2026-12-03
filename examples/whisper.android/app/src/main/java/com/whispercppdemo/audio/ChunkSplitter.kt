package com.whispercppdemo.audio

import kotlin.math.sqrt

/** A source of 16 kHz mono float audio. [read] returns null at the end of the stream. */
interface PcmSource : java.io.Closeable {
    val durationMs: Long
    fun read(max: Int): FloatArray?
    override fun close() {}
}

/**
 * Cuts a long recording into chunks of about [targetSamples], always at the quietest 100 ms found in the last
 * [searchSamples], so words are not split in half. Memory use stays at one chunk however long the recording is.
 */
class ChunkSplitter(
    private val source: PcmSource,
    private val targetSamples: Int = 60 * SAMPLE_RATE,
    private val searchSamples: Int = 8 * SAMPLE_RATE
) {
    class Chunk(val samples: FloatArray, val offsetSamples: Long)

    private var carry = FloatArray(0)
    private var consumed = 0L
    private var ended = false

    fun next(): Chunk? {
        var data = carry
        carry = FloatArray(0)
        while (!ended && data.size < targetSamples + searchSamples / 2) {
            val part = source.read(targetSamples + searchSamples / 2 - data.size)
            if (part == null) {
                ended = true
            } else if (part.isNotEmpty()) {
                data = data + part
            }
        }
        if (data.isEmpty()) {
            return null
        }
        val cut: Int
        if (ended && data.size <= targetSamples + searchSamples / 2) {
            cut = data.size
        } else {
            cut = quietestPoint(data, minOf(targetSamples, data.size))
            carry = data.copyOfRange(cut, data.size)
        }
        val chunk = Chunk(data.copyOfRange(0, cut), consumed)
        consumed += cut
        return chunk
    }

    private fun quietestPoint(data: FloatArray, limit: Int): Int {
        val hop = HOP
        var best = limit
        var bestEnergy = Float.MAX_VALUE
        var pos = maxOf(hop, limit - searchSamples)
        while (pos + hop <= limit) {
            var sum = 0f
            for (i in pos until pos + hop) {
                sum += data[i] * data[i]
            }
            val energy = sqrt(sum / hop)
            if (energy < bestEnergy) {
                bestEnergy = energy
                best = pos + hop / 2
            }
            pos += hop
        }
        return best
    }

    companion object {
        const val SAMPLE_RATE = 16000
        private const val HOP = 1600
    }
}
