package com.soniq.separation

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import org.json.JSONObject
import java.io.File
import java.nio.FloatBuffer

/** One separated stem: stereo interleaved PCM16 at 44.1 kHz. */
class StemResult(val name: String, val pcm: ShortArray)

/**
 * Offline Demucs source separation using ONNX Runtime on the CPU.
 *
 * You provide a Demucs model exported to ONNX (see tools/export_demucs_onnx.py and the README):
 *   input  : float32 [1, 2, T]   stereo waveform at 44.1 kHz (T fixed at export time)
 *   output : float32 [1, S, 2, T] (or [S, 2, T]) one stereo waveform per source
 * An optional sidecar file "<model>.json" ({"sources": ["drums","bass","other","vocals"]}) names the stems.
 *
 * This is the time-domain Demucs family. The hybrid models (htdemucs...) contain an STFT that does not export
 * to a plain ONNX graph, and are NOT supported by this class. Status: UNTESTED on a device.
 * Expect minutes per song on a Snapdragon 720G and several hundred MB of RAM.
 */
class DemucsSeparator(modelFile: File, threads: Int = 4) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inputName: String
    val segmentFrames: Int
    val sources: List<String>

    init {
        val o = OrtSession.SessionOptions()
        o.setIntraOpNumThreads(threads)
        session = env.createSession(modelFile.absolutePath, o)
        inputName = session.inputNames.first()
        val shape = (session.inputInfo[inputName]!!.info as TensorInfo).shape
        segmentFrames = if (shape.size == 3 && shape[2] > 0) shape[2].toInt() else DEFAULT_SEGMENT
        sources = readSources(File(modelFile.path + ".json").takeIf { it.exists() }
            ?: File(modelFile.parentFile, modelFile.nameWithoutExtension + ".json"))
    }

    private fun readSources(f: File): List<String> = try {
        if (f.exists()) {
            val a = JSONObject(f.readText()).getJSONArray("sources")
            (0 until a.length()).map { a.getString(it) }
        } else DEFAULT_SOURCES
    } catch (e: Exception) { DEFAULT_SOURCES }

    /** Blocking; call from a background thread. [input] is stereo interleaved PCM16 at [inputRate]. */
    fun separate(
        input: ShortArray, inputRate: Int,
        onProgress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false },
    ): List<StemResult> {
        val (l, r) = SegmentedSeparator.toPlanar44k(input, inputRate)
        val result = SegmentedSeparator.separate(l, r, segmentFrames, sources.size, ::runSegment, onProgress, cancelled)
        return sources.mapIndexed { i, name -> StemResult(name, SegmentedSeparator.toPcm16(result[i][0], result[i][1])) }
    }

    private fun runSegment(planar: FloatArray): Array<Array<FloatArray>> {
        OnnxTensor.createTensor(env, FloatBuffer.wrap(planar), longArrayOf(1, 2, segmentFrames.toLong())).use { t ->
            session.run(mapOf(inputName to t)).use { res ->
                @Suppress("UNCHECKED_CAST")
                val a = res[0].value as Array<Any>
                @Suppress("UNCHECKED_CAST")
                return if (a[0] is Array<*> && (a[0] as Array<*>)[0] is Array<*>) a[0] as Array<Array<FloatArray>>
                else a as Array<Array<FloatArray>>
            }
        }
    }

    override fun close() { session.close() }

    companion object {
        val DEFAULT_SOURCES = listOf("drums", "bass", "other", "vocals")
        const val DEFAULT_SEGMENT = 343980
    }
}
