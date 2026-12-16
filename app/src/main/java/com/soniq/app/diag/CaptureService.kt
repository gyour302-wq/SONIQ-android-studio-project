package com.soniq.app.diag

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import androidx.core.app.NotificationCompat
import com.soniq.app.R
import com.soniq.app.SoniqRuntime
import com.soniq.app.audio.NativeEngine
import com.soniq.app.audio.P
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Holds a user-consented MediaProjection and uses AudioPlaybackCapture to MEASURE what is possible:
 *  1. can SONIQ capture its own playback,
 *  2. do platform effects measurably change a signal,
 *  3. can captured audio be processed by the DSP engine and returned to the output,
 *  4. is audio of Spotify / Anghami / YouTube capturable (per-app button; the app must be playing).
 * Nothing here intercepts or replaces other apps' output; Android does not allow that without privileged access.
 */
class CaptureService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var projection: MediaProjection? = null
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                startFg()
                val code = intent.getIntExtra(EXTRA_CODE, 0)
                @Suppress("DEPRECATION")
                val data = intent.getParcelableExtra<Intent>(EXTRA_DATA)
                if (data == null) { stopSelf(); return START_NOT_STICKY }
                val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                val mp = mgr.getMediaProjection(code, data)
                mp.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() { running.value = false; stopSelf() }
                }, Handler(Looper.getMainLooper()))
                projection = mp
                running.value = true
                job = scope.launch { runBuiltinTests() }
            }
            ACTION_TEST_APP -> {
                val pkg = intent.getStringExtra(EXTRA_PKG) ?: return START_NOT_STICKY
                scope.launch { testApp(pkg) }
            }
            ACTION_STOP -> { stopSelf() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running.value = false
        job?.cancel(); scope.cancel()
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        super.onDestroy()
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel("soniq_capture", "SONIQ capture tests", NotificationManager.IMPORTANCE_LOW))
        val n: Notification = NotificationCompat.Builder(this, "soniq_capture")
            .setSmallIcon(R.drawable.ic_stat).setContentTitle("SONIQ capture tests running")
            .setContentText("Measuring audio capture compatibility").setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(2002, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(2002, n)
    }

    // ------------------------------------------------------------------ audio helpers
    private val rate = 48000

    private fun newRecord(uid: Int?, excludeOwn: Boolean = false, usages: IntArray = intArrayOf(AudioAttributes.USAGE_MEDIA)): AudioRecord? {
        val mp = projection ?: return null
        val b = AudioPlaybackCaptureConfiguration.Builder(mp)
        usages.forEach { b.addMatchingUsage(it) }
        if (uid != null) b.addMatchingUid(uid)
        if (excludeOwn) b.excludeUid(Process.myUid())
        val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
        return try {
            AudioRecord.Builder().setAudioFormat(fmt).setAudioPlaybackCaptureConfig(b.build())
                .setBufferSizeInBytes(rate * 4).build()
        } catch (t: Throwable) { null }
    }

    /** Reads for [ms] milliseconds and returns the dBFS RMS of everything captured. */
    private suspend fun captureDb(rec: AudioRecord, ms: Int): Double {
        val buf = ShortArray(2 * 480)
        var sum = 0.0; var n = 0L
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end && scope.isActive) {
            val r = rec.read(buf, 0, buf.size)
            if (r <= 0) { delay(5); continue }
            for (i in 0 until r) { val v = buf[i] / 32768.0; sum += v * v }
            n += r
        }
        return if (n == 0L) -120.0 else Diagnostics.db(Math.sqrt(sum / n))
    }

    private inner class Tone(val usage: Int, val freq: Double = 1000.0, val amp: Double = 0.2) {
        val track: AudioTrack = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(rate * 2).setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        private var j: Job? = null
        fun start() {
            track.play()
            j = scope.launch {
                val chunk = Diagnostics.toneShorts(freq, amp, rate, 0.1)   // 100 ms = exactly 100 periods of 1 kHz
                while (isActive) track.write(chunk, 0, chunk.size)
            }
        }
        fun stop() { j?.cancel(); try { track.stop() } catch (_: Exception) {}; track.release() }
    }

    // ------------------------------------------------------------------ built-in tests
    private suspend fun runBuiltinTests() {
        val G = Diagnostics.G_CAPTURE
        try {
            captureOwn(G)
            measureEffects(G)
            loopTest(G)
        } catch (t: Throwable) {
            Diagnostics.put(DiagItem(G, "Capture test run", DStatus.FAIL, "${t.javaClass.simpleName}: ${t.message}"))
        }
        Diagnostics.put(DiagItem(G, "Replacing other apps' output", DStatus.INFO,
            "Not possible without system privileges: Android cannot mute another app's stream for a normal app, so captured audio can only be played in addition to the original (you would hear both, offset by the latency measured above)."))
    }

    private suspend fun captureOwn(G: String) {
        val rec = newRecord(Process.myUid())
        if (rec == null) {
            Diagnostics.put(DiagItem(G, "Capture SONIQ's own playback", DStatus.FAIL, "AudioRecord with playback-capture config could not be created (is the RECORD_AUDIO permission granted?)"))
            return
        }
        val t = Tone(AudioAttributes.USAGE_MEDIA); t.start()
        rec.startRecording(); delay(300)
        val level = captureDb(rec, 1200)
        rec.stop(); rec.release(); t.stop()
        // a 0.2 amplitude sine has an RMS of about -17 dBFS
        val ok = abs(level - (-17.0)) < 4.0
        Diagnostics.put(DiagItem(G, "Capture SONIQ's own playback", if (ok) DStatus.PASS else DStatus.FAIL,
            "captured %.1f dBFS from a -17 dBFS test tone".format(level)))
    }

    private suspend fun measureEffects(G: String) {
        measure(G, "LoudnessEnhancer on own session (+10 dB requested)", expectDb = 6.0) { sid ->
            LoudnessEnhancer(sid).also { it.setTargetGain(1000); it.enabled = true }
        }
        measure(G, "Equalizer on own session (max boost at 1 kHz band)", expectDb = 3.0) { sid ->
            Equalizer(0, sid).also { e ->
                val r = e.bandLevelRange
                var best = 0; var bd = Int.MAX_VALUE
                for (b in 0 until e.numberOfBands) {
                    val d = abs(e.getCenterFreq(b.toShort()) - 1_000_000)
                    if (d < bd) { bd = d; best = b }
                }
                e.setBandLevel(best.toShort(), r[1]); e.enabled = true
            }
        }
        if (Build.VERSION.SDK_INT >= 28) measure(G, "Dynamics Processing on own session (+10 dB input gain)", expectDb = 6.0) { sid ->
            DynamicsProcessing(sid).also { it.setInputGainAllChannelsTo(10f); it.enabled = true }
        }
    }

    /** Plays a tone, captures it before and after enabling [make]'s effect on the track's session, and compares. */
    private suspend fun measure(G: String, title: String, expectDb: Double, make: (Int) -> AudioEffect) {
        val rec = newRecord(Process.myUid())
        if (rec == null) { Diagnostics.put(DiagItem(G, title, DStatus.FAIL, "capture unavailable")); return }
        val t = Tone(AudioAttributes.USAGE_MEDIA); t.start()
        var fx: AudioEffect? = null
        try {
            rec.startRecording(); delay(300)
            val before = captureDb(rec, 700)
            fx = make(t.track.audioSessionId)
            delay(400)
            captureDb(rec, 200)   // flush buffered pre-effect audio
            val after = captureDb(rec, 700)
            val d = after - before
            Diagnostics.put(
                if (d >= expectDb) DiagItem(G, title, DStatus.PASS, "measured %+.1f dB change (before %.1f, after %.1f dBFS)".format(d, before, after))
                else DiagItem(G, title, DStatus.FAIL,
                    "measured only %+.1f dB (expected >= %.0f). Either this ROM ignores the effect on this session, or capture taps the audio before effects. Not verified.".format(d, expectDb))
            )
        } catch (e: Throwable) {
            Diagnostics.put(DiagItem(G, title, DStatus.FAIL, "${e.javaClass.simpleName}: ${e.message}"))
        } finally {
            try { fx?.release() } catch (_: Exception) {}
            try { rec.stop() } catch (_: Exception) {}
            rec.release(); t.stop()
        }
    }

    /** capture -> SONIQ DSP (+6 dB loudness) -> AudioTrack (USAGE_GAME so it is not re-captured). */
    private suspend fun loopTest(G: String) {
        val title = "Capture -> SONIQ DSP -> output loop"
        val rec = newRecord(Process.myUid())
        if (rec == null) { Diagnostics.put(DiagItem(G, title, DStatus.FAIL, "capture unavailable")); return }
        val src = Tone(AudioAttributes.USAGE_MEDIA)
        val eng = NativeEngine()
        eng.prepare(rate)
        eng.setParam(P.MASTER, 1f); eng.setParam(P.LOUD_ENABLE, 1f); eng.setParam(P.LOUD_GAIN, 6f)
        val out = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(rate / 5 * 4).setTransferMode(AudioTrack.MODE_STREAM).build()
        try {
            src.start(); rec.startRecording(); out.play(); delay(300)
            val blk = 480                               // 10 ms
            val sBuf = ShortArray(2 * blk); val fBuf = FloatArray(2 * blk)
            var framesIn = 0L; var framesOut = 0L
            var inSum = 0.0; var outSum = 0.0; var cnt = 0L
            var worstMs = 0L; var totalMs = 0L; var blocks = 0
            val end = System.currentTimeMillis() + 2500
            while (System.currentTimeMillis() < end && scope.isActive) {
                val r = rec.read(sBuf, 0, sBuf.size)
                if (r <= 0) continue
                val t0 = System.nanoTime()
                val frames = r / 2
                for (i in 0 until r) fBuf[i] = sBuf[i] / 32768f
                for (i in 0 until r) { inSum += fBuf[i] * fBuf[i] }
                eng.process(fBuf, frames)
                for (i in 0 until r) { outSum += fBuf[i] * fBuf[i]; sBuf[i] = (fBuf[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
                cnt += r
                val w = out.write(sBuf, 0, r)
                val ms = (System.nanoTime() - t0) / 1_000_000
                worstMs = maxOf(worstMs, ms); totalMs += ms; blocks++
                framesIn += frames; framesOut += w / 2
            }
            val gain = if (inSum > 0) 10 * Math.log10(outSum / inSum) else Double.NaN
            val ok = framesOut == framesIn && framesIn > rate && abs(gain - 6.0) < 1.5
            Diagnostics.put(DiagItem(G, title, if (ok) DStatus.PASS else DStatus.FAIL,
                "captured %d frames, returned %d frames to output; DSP gain on captured audio %+.1f dB (expected +6); processing+write %.1f ms/block avg, %d ms worst; output buffer %d ms. Audible output must be confirmed by ear."
                    .format(framesIn, framesOut, gain, if (blocks > 0) totalMs.toDouble() / blocks else 0.0, worstMs, 200)))
        } catch (e: Throwable) {
            Diagnostics.put(DiagItem(G, title, DStatus.FAIL, "${e.javaClass.simpleName}: ${e.message}"))
        } finally {
            try { rec.stop() } catch (_: Exception) {}
            rec.release(); src.stop(); try { out.stop() } catch (_: Exception) {}; out.release()
        }
    }

    // ------------------------------------------------------------------ other apps
    private suspend fun testApp(pkg: String) {
        val G = Diagnostics.G_CAPTURE
        val app = Diagnostics.apps.firstOrNull { it.pkg == pkg } ?: return
        val title = "${app.label} - playback capture"
        val uid = try { packageManager.getApplicationInfo(pkg, 0).uid } catch (e: Exception) {
            Diagnostics.put(DiagItem(G, title, DStatus.UNTESTED, "${app.label} is not installed.")); return
        }
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (!am.isMusicActive) {
            Diagnostics.put(DiagItem(G, title, DStatus.UNTESTED, "Nothing is playing. Start playback in ${app.label}, then press Test again."))
            return
        }
        val rec = newRecord(uid, usages = intArrayOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN))
        if (rec == null) { Diagnostics.put(DiagItem(G, title, DStatus.FAIL, "could not create capture record")); return }
        Diagnostics.put(DiagItem(G, title, DStatus.INFO, "Listening for 3 seconds..."))
        try {
            rec.startRecording()
            val level = captureDb(rec, 3000)
            Diagnostics.put(
                if (level > -70.0) DiagItem(G, title, DStatus.PASS, "captured audio from ${app.label} at %.1f dBFS: this app allows playback capture. Processed audio could be played back in addition to the original, not instead of it.".format(level))
                else DiagItem(G, title, DStatus.FAIL, "music is active but capture of ${app.label} returned silence (%.1f dBFS). The app blocks capture (allowAudioPlaybackCapture=false / DRM) - or a different app was the one playing. Capture-based processing is not possible for it.".format(level))
            )
        } finally { try { rec.stop() } catch (_: Exception) {}; rec.release() }
    }

    companion object {
        const val ACTION_START = "com.soniq.app.CAPTURE_START"
        const val ACTION_TEST_APP = "com.soniq.app.CAPTURE_TEST_APP"
        const val ACTION_STOP = "com.soniq.app.CAPTURE_STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val EXTRA_PKG = "pkg"
        val running = MutableStateFlow(false)

        fun start(ctx: Context, resultCode: Int, data: Intent) {
            val i = Intent(ctx, CaptureService::class.java).setAction(ACTION_START)
                .putExtra(EXTRA_CODE, resultCode).putExtra(EXTRA_DATA, data)
            androidx.core.content.ContextCompat.startForegroundService(ctx, i)
        }
        fun testApp(ctx: Context, pkg: String) {
            ctx.startService(Intent(ctx, CaptureService::class.java).setAction(ACTION_TEST_APP).putExtra(EXTRA_PKG, pkg))
        }
        fun stop(ctx: Context) { ctx.startService(Intent(ctx, CaptureService::class.java).setAction(ACTION_STOP)) }
    }
}
