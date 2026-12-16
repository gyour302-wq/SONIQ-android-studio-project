package com.soniq.app.studio

import android.content.Context
import android.net.Uri
import com.soniq.app.SoniqRuntime
import com.soniq.app.audio.Decoder
import com.soniq.app.audio.P
import com.soniq.app.audio.Wav
import com.soniq.separation.DemucsSeparator
import com.soniq.separation.StemResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.CancellationException

/**
 * State and operations of the Audio Studio: import a file, change tempo / pitch / trim, optionally bake in
 * SONIQ's effects, preview, export WAV, and run offline Demucs stem separation.
 * Tempo and pitch use WSOLA time-stretching and resampling in the native library (measured by the host tests).
 */
object StudioModel {
    class Source(val title: String, val pcm: ShortArray, val frames: Int, val rate: Int) {
        val seconds get() = frames.toDouble() / rate
    }

    val source = MutableStateFlow<Source?>(null)
    val busy = MutableStateFlow<String?>(null)
    val message = MutableStateFlow<String?>(null)
    val tempo = MutableStateFlow(1f)
    val pitch = MutableStateFlow(0f)
    val trim = MutableStateFlow(0f..1f)          // fraction of the source
    val applyEffects = MutableStateFlow(true)
    val stems = MutableStateFlow<List<StemResult>>(emptyList())
    val separationProgress = MutableStateFlow<Float?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var sepJob: Job? = null

    fun importFile(ctx: Context, uri: Uri) {
        scope.launch {
            busy.value = "Decoding audio..."
            try {
                var rate = 44100
                var arr = ShortArray(1 shl 20)
                var n = 0
                Decoder.decode(ctx, uri, onFormat = { rate = it.sampleRate; true }, onChunk = { buf, frames ->
                    if (n + frames * 2 > arr.size) arr = arr.copyOf(maxOf(arr.size * 2, n + frames * 2))
                    System.arraycopy(buf, 0, arr, n, frames * 2)
                    n += frames * 2
                    true
                })
                val title = Decoder.meta(ctx, uri).title
                source.value = Source(title, arr.copyOf(n), n / 2, rate)
                stems.value = emptyList()
                trim.value = 0f..1f
                message.value = "Loaded $title"
            } catch (t: Throwable) { message.value = "Import failed: ${t.message ?: t.javaClass.simpleName}" }
            busy.value = null
        }
    }

    fun useAsSource(title: String, pcm: ShortArray) {
        source.value = Source(title, pcm, pcm.size / 2, 44100)
        trim.value = 0f..1f
    }

    private fun render(): ShortArray? {
        val s = source.value ?: return null
        val params = if (applyEffects.value) SoniqRuntime.settings.value.v.copyOf().also { it[P.MASTER] = 1f } else null
        val t = trim.value
        return SoniqRuntime.engine.renderOffline(
            s.pcm, s.frames, s.rate, tempo.value.toDouble(), pitch.value.toDouble(), params,
            (t.start * s.frames).toLong(), (t.endInclusive * s.frames).toLong())
    }

    fun preview() {
        val s = source.value ?: return
        scope.launch {
            busy.value = "Rendering preview..."
            try {
                val out = render()
                if (out == null || out.isEmpty()) message.value = "Nothing to play (empty trim range)"
                else SoniqRuntime.player.loadPcm("${s.title} (studio)", out, out.size / 2, s.rate, false)
            } catch (t: Throwable) { message.value = "Render failed: ${t.message ?: t.javaClass.simpleName}" }
            busy.value = null
        }
    }

    fun export(ctx: Context, uri: Uri) {
        val s = source.value ?: return
        scope.launch {
            busy.value = "Rendering and writing WAV..."
            try {
                val out = render() ?: return@launch
                ctx.contentResolver.openOutputStream(uri)!!.use { Wav.write(it, out, out.size / 2, s.rate) }
                message.value = "Exported %.1f s as 16-bit WAV".format(out.size / 2.0 / s.rate)
            } catch (t: Throwable) { message.value = "Export failed: ${t.message ?: t.javaClass.simpleName}" }
            busy.value = null
        }
    }

    fun exportPcm(ctx: Context, uri: Uri, pcm: ShortArray, rate: Int) {
        scope.launch {
            try {
                ctx.contentResolver.openOutputStream(uri)!!.use { Wav.write(it, pcm, pcm.size / 2, rate) }
                message.value = "Exported stem as WAV"
            } catch (t: Throwable) { message.value = "Export failed: ${t.message ?: t.javaClass.simpleName}" }
        }
    }

    fun previewPcm(title: String, pcm: ShortArray) {
        SoniqRuntime.player.loadPcm(title, pcm, pcm.size / 2, 44100, false)
    }

    /** Sum of every stem except vocals. */
    fun instrumental(): ShortArray? {
        val list = stems.value.filter { !it.name.equals("vocals", true) }
        if (list.isEmpty()) return null
        val out = ShortArray(list[0].pcm.size)
        for (i in out.indices) {
            var v = 0
            for (s in list) v += s.pcm[i]
            out[i] = v.coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    fun cancelSeparation() { sepJob?.cancel() }

    fun separate(ctx: Context, modelUri: Uri, sidecarUri: Uri?) {
        val s = source.value ?: return
        sepJob?.cancel()
        sepJob = scope.launch {
            separationProgress.value = 0f
            stems.value = emptyList()
            try {
                val model = File(ctx.cacheDir, "demucs_model.onnx")
                val side = File(ctx.cacheDir, "demucs_model.onnx.json")
                ctx.contentResolver.openInputStream(modelUri)!!.use { i -> model.outputStream().use { o -> i.copyTo(o) } }
                if (sidecarUri != null) ctx.contentResolver.openInputStream(sidecarUri)!!.use { i -> side.outputStream().use { o -> i.copyTo(o) } }
                else side.delete()

                val t = trim.value
                val a = (t.start * s.frames).toInt(); val b = (t.endInclusive * s.frames).toInt()
                val region = s.pcm.copyOfRange(2 * a, 2 * b)
                DemucsSeparator(model).use { sep ->
                    val res = sep.separate(region, s.rate, onProgress = { separationProgress.value = it },
                        cancelled = { !(sepJob?.isActive ?: false) })
                    stems.value = res
                    message.value = "Separated into: ${res.joinToString { it.name }}"
                }
            } catch (c: CancellationException) {
                message.value = "Separation cancelled"
            } catch (t: Throwable) {
                message.value = "Separation failed: ${t.message ?: t.javaClass.simpleName}"
            }
            separationProgress.value = null
        }
    }
}
