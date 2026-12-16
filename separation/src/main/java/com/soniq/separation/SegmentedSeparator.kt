package com.soniq.separation

import java.util.concurrent.CancellationException
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt

/** Runs the neural network on one segment. Input: [left(T), right(T)] concatenated, normalised. Output: [stem][channel][T]. */
typealias ModelRunner = (FloatArray) -> Array<Array<FloatArray>>

/**
 * Model-independent part of Demucs-style inference (the same procedure as demucs.apply.apply_model):
 * normalise the mixture, cut it into fixed-length overlapping segments, run the model on each,
 * cross-fade the segment outputs with a triangular window and undo the normalisation.
 * Pure Kotlin, no Android or ONNX dependency, so it can be unit-tested on the JVM.
 */
object SegmentedSeparator {
    const val RATE = 44100

    /** Stereo interleaved PCM16 at [srcRate] -> planar float L/R at 44.1 kHz (linear interpolation). */
    fun toPlanar44k(pcm: ShortArray, srcRate: Int): Pair<FloatArray, FloatArray> {
        val frames = pcm.size / 2
        if (frames == 0) return Pair(FloatArray(0), FloatArray(0))
        if (srcRate == RATE) {
            return Pair(FloatArray(frames) { pcm[2 * it] / 32768f }, FloatArray(frames) { pcm[2 * it + 1] / 32768f })
        }
        val outFrames = (frames.toLong() * RATE / srcRate).toInt()
        val l = FloatArray(outFrames); val r = FloatArray(outFrames)
        val step = srcRate.toDouble() / RATE
        for (i in 0 until outFrames) {
            val p = i * step
            val i0 = p.toInt().coerceAtMost(frames - 1)
            val i1 = (i0 + 1).coerceAtMost(frames - 1)
            val t = (p - i0).toFloat()
            l[i] = (pcm[2 * i0] * (1 - t) + pcm[2 * i1] * t) / 32768f
            r[i] = (pcm[2 * i0 + 1] * (1 - t) + pcm[2 * i1 + 1] * t) / 32768f
        }
        return Pair(l, r)
    }

    fun toPcm16(l: FloatArray, r: FloatArray): ShortArray {
        val out = ShortArray(l.size * 2)
        for (i in l.indices) {
            out[2 * i] = (l[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            out[2 * i + 1] = (r[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        return out
    }

    /**
     * @return [stem][channel][frame] at 44.1 kHz, same length as the input.
     * @throws CancellationException when [cancelled] returns true between segments.
     */
    fun separate(
        left: FloatArray, right: FloatArray, segment: Int, stems: Int,
        run: ModelRunner, progress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false },
    ): Array<Array<FloatArray>> {
        require(segment >= 64) { "segment too short" }
        val n = left.size
        val out = Array(stems) { Array(2) { FloatArray(n) } }
        if (n == 0) return out

        // normalisation statistics on the mono mix
        var sum = 0.0
        for (i in 0 until n) sum += 0.5 * (left[i] + right[i])
        val mean = (sum / n).toFloat()
        var v = 0.0
        for (i in 0 until n) { val d = 0.5 * (left[i] + right[i]) - mean; v += d * d }
        var std = sqrt(v / n).toFloat()
        if (std < 1e-6f) std = 1f

        val overlap = segment / 4
        val stride = segment - overlap
        val count = if (n <= segment) 1 else ceil((n - segment).toDouble() / stride).toInt() + 1
        val w = FloatArray(segment) { min(it + 1, segment - it).toFloat() }   // triangular cross-fade weights
        val sumW = FloatArray(n)
        val buf = FloatArray(2 * segment)

        for (idx in 0 until count) {
            if (cancelled()) throw CancellationException("Separation cancelled")
            val start = idx * stride
            val len = min(segment, n - start)
            java.util.Arrays.fill(buf, 0f)
            for (i in 0 until len) {
                buf[i] = (left[start + i] - mean) / std
                buf[segment + i] = (right[start + i] - mean) / std
            }
            val res = run(buf)
            check(res.size == stems) { "Model returned ${res.size} stems, expected $stems" }
            for (s in 0 until stems) for (c in 0 until 2) {
                val src = res[s][c]
                val dst = out[s][c]
                for (i in 0 until len) dst[start + i] += src[i] * w[i]
            }
            for (i in 0 until len) sumW[start + i] += w[i]
            progress((idx + 1).toFloat() / count)
        }
        for (s in 0 until stems) for (c in 0 until 2) {
            val d = out[s][c]
            // The mixture's DC offset is deliberately not added back: stems then sum to (mix - DC), which is inaudible.
            for (i in 0 until n) d[i] = d[i] / sumW[i] * std
        }
        return out
    }
}
