package com.soniq.app.audio

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlayerState(
    val title: String = "",
    val duration: Double = 0.0,
    val position: Double = 0.0,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
)

/** Controls SONIQ's own player (decode -> native Oboe stream -> DSP engine). */
class PlayerController(private val ctx: Context, private val engine: NativeEngine) {
    val state = MutableStateFlow(PlayerState())
    /** [peakL, peakR, gainReductionDb, 8D lateral, 16 bands] refreshed ~20x/s while the UI is visible. */
    val meters = MutableStateFlow(FloatArray(20))
    @Volatile var uiVisible = false
        set(v) { field = v; engine.setAnalyzer(v) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var decodeJob: Job? = null
    private val buf = FloatArray(20)

    init {
        scope.launch {
            while (isActive) {
                val playing = engine.isPlaying()
                if (uiVisible || playing) {
                    engine.meters(buf)
                    meters.value = buf.copyOf()
                    val finished = engine.finished()
                    state.update {
                        it.copy(position = engine.position(), duration = engine.duration(), playing = playing && !finished)
                    }
                }
                delay(if (uiVisible) 50 else 400)
            }
        }
    }

    fun load(uri: Uri, autoPlay: Boolean = true) {
        decodeJob?.cancel()
        engine.pause()
        engine.setEngineEnabled(true)
        state.value = PlayerState(title = Decoder.meta(ctx, uri).title, loading = true)
        decodeJob = scope.launch(Dispatchers.IO) {
            var started = false
            try {
                Decoder.decode(ctx, uri,
                    onFormat = { f -> engine.pcmBegin(f.sampleRate, f.estFrames) },
                    onChunk = { data, n ->
                        if (!isActive) return@decode false
                        val written = engine.pcmAppend(data, n)
                        if (written < n) return@decode false  // capacity exhausted: keep what fits
                        if (!started && autoPlay && engine.duration() > 1.0) { started = true; play() }
                        true
                    })
                engine.pcmEnd()
                state.update { it.copy(loading = false, loaded = true, duration = engine.duration()) }
                if (!started && autoPlay) play()
            } catch (e: Exception) {
                engine.pcmEnd()
                state.update { it.copy(loading = false, error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    /** Loads already-decoded stereo PCM16 (Studio preview). [applyLiveEngine] false when effects are already baked in. */
    fun loadPcm(title: String, pcm: ShortArray, frames: Int, rate: Int, applyLiveEngine: Boolean) {
        decodeJob?.cancel()
        engine.pause()
        if (!engine.pcmBegin(rate, frames.toLong())) { state.update { it.copy(error = "Out of memory") }; return }
        engine.pcmAppend(pcm, frames)
        engine.pcmEnd()
        engine.setEngineEnabled(applyLiveEngine)
        state.value = PlayerState(title = title, duration = frames.toDouble() / rate, loaded = true)
        play()
    }

    fun play() { engine.play() }
    fun pause() {
        engine.pause()
        scope.launch { delay(250); if (!engine.isPlaying()) engine.stopStream() }  // release the audio device
    }
    fun toggle() { if (engine.isPlaying()) pause() else play() }
    fun seek(sec: Double) { engine.seek(sec); if (!engine.isPlaying() && state.value.loaded) play() }
    fun stop() { decodeJob?.cancel(); engine.pause(); engine.stopStream() }
}
