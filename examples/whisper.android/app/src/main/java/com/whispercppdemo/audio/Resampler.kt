package com.whispercppdemo.audio

import kotlin.math.ceil
import kotlin.math.floor

/**
 * Streaming mono resampler to [dstRate]. Down-sampling averages every source sample that falls inside an output
 * sample (a box filter, so there is no aliasing hiss); up-sampling interpolates linearly.
 */
class Resampler(private val srcRate: Int, private val dstRate: Int = 16000) {
    private val ratio = srcRate.toDouble() / dstRate
    private var buf = FloatArray(0)
    private var bufStart = 0L        // global index of buf[0]
    private var nextOut = 0L         // next output sample to produce

    fun push(input: FloatArray, count: Int): FloatArray {
        if (srcRate == dstRate) {
            return input.copyOf(count)
        }
        val merged = FloatArray(buf.size + count)
        System.arraycopy(buf, 0, merged, 0, buf.size)
        System.arraycopy(input, 0, merged, buf.size, count)
        buf = merged
        val end = bufStart + buf.size
        val out = ArrayList<Float>()
        while (true) {
            val start = nextOut * ratio
            val stop = start + ratio
            val v: Float
            if (ratio >= 1.0) {
                if (ceil(stop) > end) {
                    break
                }
                val first = floor(start).toLong()
                val last = ceil(stop).toLong() - 1
                var sum = 0.0
                for (i in first..last) {
                    val lo = maxOf(i.toDouble(), start)
                    val hi = minOf(i + 1.0, stop)
                    sum += buf[(i - bufStart).toInt()] * (hi - lo)
                }
                v = (sum / ratio).toFloat()
            } else {
                val i0 = floor(start).toLong()
                if (i0 + 1 >= end) {
                    break
                }
                val frac = (start - i0).toFloat()
                v = buf[(i0 - bufStart).toInt()] * (1 - frac) + buf[(i0 + 1 - bufStart).toInt()] * frac
            }
            out.add(v)
            nextOut++
        }
        val keepFrom = maxOf(bufStart, floor(nextOut * ratio).toLong() - 1)
        val drop = (keepFrom - bufStart).toInt().coerceIn(0, buf.size)
        if (drop > 0) {
            buf = buf.copyOfRange(drop, buf.size)
            bufStart += drop
        }
        return out.toFloatArray()
    }
}
