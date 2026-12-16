// JVM check of the model-independent separation logic (no Android / ONNX needed). Run with tools/check_separation.sh
import com.soniq.separation.SegmentedSeparator
import java.util.concurrent.CancellationException
import kotlin.math.abs
import kotlin.math.sin

fun main() {
    var failures = 0
    fun check(name: String, ok: Boolean, detail: String) {
        println("[${if (ok) "PASS" else "FAIL"}] $name: $detail")
        if (!ok) failures++
    }

    val seg = 4096
    // Fake "model": splits the (normalised) input into 70% / 30% stems. A correct pipeline must give back
    // stem0 == 0.7 * original and stem0 + stem1 == original, regardless of segment boundaries.
    val fake: (FloatArray) -> Array<Array<FloatArray>> = { x ->
        val t = x.size / 2
        Array(2) { s -> Array(2) { c -> FloatArray(t) { i -> x[c * t + i] * (if (s == 0) 0.7f else 0.3f) } } }
    }
    for (n in intArrayOf(1000, seg, 10 * seg + 123, 3 * seg - 1)) {
        val l = FloatArray(n) { 0.4f * sin(it * 0.05f) + 0.1f }
        val r = FloatArray(n) { 0.3f * sin(it * 0.031f) - 0.05f }
        val out = SegmentedSeparator.separate(l, r, seg, 2, fake)
        var mean = 0.0; for (i in 0 until n) mean += 0.5 * (l[i] + r[i]); val m = (mean / n).toFloat()   // DC is removed by design
        var maxErr = 0f; var sumErr = 0f
        for (i in 0 until n) {
            maxErr = maxOf(maxErr, abs(out[0][0][i] - 0.7f * (l[i] - m)), abs(out[0][1][i] - 0.7f * (r[i] - m)))
            sumErr = maxOf(sumErr, abs(out[0][0][i] + out[1][0][i] - (l[i] - m)))
        }
        check("segmenting n=$n", out[0][0].size == n && maxErr < 1e-4f && sumErr < 1e-4f, "max stem error %.2e, stems-sum error %.2e".format(maxErr, sumErr))
    }

    var cancelled = false
    try {
        SegmentedSeparator.separate(FloatArray(50000), FloatArray(50000), seg, 2, fake, cancelled = { true })
    } catch (e: CancellationException) { cancelled = true }
    check("cancellation", cancelled, "CancellationException thrown")

    var last = 0f
    SegmentedSeparator.separate(FloatArray(50000) { 0.1f }, FloatArray(50000) { 0.1f }, seg, 2, fake, progress = { last = it })
    check("progress", abs(last - 1f) < 1e-6f, "final progress $last")

    val tone = ShortArray(2 * 22050 * 2) { i -> (10000 * sin(2 * Math.PI * 1000 * (i / 2) / 22050.0)).toInt().toShort() }
    val (l, _) = SegmentedSeparator.toPlanar44k(tone, 22050)
    var zc = 0; var first = -1; var lastZc = -1
    for (i in 1 until l.size) if (l[i - 1] < 0 && l[i] >= 0) { if (first < 0) first = i; lastZc = i; zc++ }
    val f = (zc - 1) * 44100.0 / (lastZc - first)
    check("resample 22.05k -> 44.1k", abs(l.size - 2 * 44100) <= 2 && abs(f - 1000) < 5, "frames ${l.size}, tone %.1f Hz".format(f))

    println("$failures failure(s)")
    if (failures > 0) System.exit(1)
}
