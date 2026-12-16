package com.soniq.app.audio

/** Thin JNI wrapper around the C++ Oboe player + DSP engine. One instance per process. */
class NativeEngine {
    @Volatile private var h: Long = nCreate()

    fun open(deviceId: Int = 0) = nOpen(h, deviceId)
    fun start() = nStart(h)
    fun play() = nPlay(h)
    fun pause() = nPause(h)
    fun stopStream() = nStopStream(h)
    fun pcmBegin(rate: Int, capacityFrames: Long) = nPcmBegin(h, rate, capacityFrames)
    fun pcmAppend(data: ShortArray, frames: Int) = nPcmAppend(h, data, frames)
    fun pcmEnd() = nPcmEnd(h)
    fun seek(sec: Double) = nSeek(h, sec)
    fun position() = nPosition(h)
    fun duration() = nDuration(h)
    fun isPlaying() = nIsPlaying(h)
    fun finished() = nFinished(h)
    fun sessionId() = nSessionId(h)
    fun setEngineEnabled(on: Boolean) = nSetEngineEnabled(h, on)
    fun setParam(id: Int, v: Float) = nSetParam(h, id, v)
    fun setAnalyzer(on: Boolean) = nSetAnalyzer(h, on)
    fun info(): String = nInfo(h)
    /** Block processing without a stream (use on a dedicated instance only). */
    fun prepare(rate: Int) = nPrepare(h, rate)
    fun process(buf: FloatArray, frames: Int) = nProcess(h, buf, frames)

    /** [peakL, peakR, gainReductionDb, 8D lateral, 16 spectrum bands] */
    fun meters(out: FloatArray) = nMeters(h, out)

    fun applyAll(s: Settings) { for (i in 0 until P.COUNT) setParam(i, s[i]) }

    /** Measured DSP self-test results ("PASS|FAIL\tname\tdetail" per line). */
    fun selfTest(rate: Int): String = nSelfTest(rate)

    fun renderOffline(pcm: ShortArray, frames: Int, rate: Int, tempo: Double, semitones: Double,
                      params: FloatArray?, trimStart: Long, trimEnd: Long): ShortArray =
        nRenderOffline(pcm, frames, rate, tempo, semitones, params, trimStart, trimEnd)

    @Synchronized
    fun release() {
        val handle = h
        if (handle != 0L) {
            h = 0L
            nDestroy(handle)
        }
    }

    private external fun nCreate(): Long
    private external fun nDestroy(h: Long)
    private external fun nOpen(h: Long, dev: Int): Boolean
    private external fun nStart(h: Long): Boolean
    private external fun nPlay(h: Long)
    private external fun nPause(h: Long)
    private external fun nStopStream(h: Long)
    private external fun nPcmBegin(h: Long, rate: Int, capacityFrames: Long): Boolean
    private external fun nPcmAppend(h: Long, data: ShortArray, frames: Int): Int
    private external fun nPcmEnd(h: Long)
    private external fun nSeek(h: Long, s: Double)
    private external fun nPosition(h: Long): Double
    private external fun nDuration(h: Long): Double
    private external fun nIsPlaying(h: Long): Boolean
    private external fun nFinished(h: Long): Boolean
    private external fun nSessionId(h: Long): Int
    private external fun nSetEngineEnabled(h: Long, on: Boolean)
    private external fun nSetParam(h: Long, id: Int, v: Float)
    private external fun nSetAnalyzer(h: Long, on: Boolean)
    private external fun nMeters(h: Long, out: FloatArray)
    private external fun nInfo(h: Long): String
    private external fun nPrepare(h: Long, rate: Int)
    private external fun nProcess(h: Long, buf: FloatArray, frames: Int)
    private external fun nSelfTest(rate: Int): String
    private external fun nRenderOffline(pcm: ShortArray, frames: Int, rate: Int, tempo: Double, semitones: Double,
                                        params: FloatArray?, trimStart: Long, trimEnd: Long): ShortArray

    companion object {
        init { System.loadLibrary("soniq_native") }
    }
}
