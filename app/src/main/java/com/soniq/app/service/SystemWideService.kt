package com.soniq.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.audiofx.DynamicsProcessing
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.soniq.app.R
import com.soniq.app.SoniqRuntime
import com.soniq.app.audio.NativeEngine
import com.soniq.app.audio.P
import com.soniq.app.audio.Settings
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * User-consented playback capture and replay. A source session is muted only after AudioRecord
 * has returned non-silent samples for that UID. Capture-blocked sources are never muted or replayed.
 */
class SystemWideService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pumps = LinkedHashMap<Int, SourcePump>()
    private var projection: MediaProjection? = null
    private var monitorJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> startCapture(intent)
            else -> if (projection == null) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        if (projection != null) return
        startForegroundCompat()
        if (checkSelfPermission(android.Manifest.permission.DUMP) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            state.value = "إذن DUMP غير موجود؛ لم يبدأ الالتقاط."
            stopSelf()
            return
        }
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        @Suppress("DEPRECATION")
        val resultData = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
        if (resultData == null) {
            state.value = "لم يصل إذن مشاركة الصوت؛ أوقف الوضع."
            stopSelf()
            return
        }

        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mp = manager.getMediaProjection(resultCode, resultData)
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    state.value = "أوقف Android مشاركة الصوت؛ تم استعادة جلسات الصوت."
                    stopSelf()
                }
            }, Handler(Looper.getMainLooper()))
            projection = mp
            running.value = true
            state.value = "يبحث عن جلسات صوت؛ شغّل الصوت في التطبيق المطلوب."
            monitorJob = scope.launch { monitorSessions() }
            scope.launch {
                SoniqRuntime.settings.collect { current ->
                    val effective = current.with(P.MASTER, 1f)
                    pumps.values.toList().forEach { it.applySettings(effective) }
                }
            }
        } catch (t: Throwable) {
            state.value = "تعذر بدء الالتقاط: ${t.message ?: t.javaClass.simpleName}"
            stopSelf()
        }
    }

    override fun onDestroy() {
        running.value = false
        state.value = "متوقف"
        sources.value = emptyList()
        monitorJob?.cancel()
        pumps.values.toList().forEach { it.stop() }
        pumps.clear()
        projection?.let { mp ->
            try { mp.stop() } catch (_: RuntimeException) {}
        }
        projection = null
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun monitorSessions() {
        while (scope.isActive) {
            val active = try {
                withContext(Dispatchers.IO) { readPlaybackSessions() }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                state.value = "تعذر قراءة جلسات الصوت. تحقق من إذن DUMP: ${t.message ?: t.javaClass.simpleName}"
                emptyList()
            }
            val byUid = active.filter { it.uid != Process.myUid() && it.sessionId > 0 }.groupBy { it.uid }

            (pumps.keys - byUid.keys).toList().forEach { uid ->
                pumps.remove(uid)?.stop()
            }
            byUid.forEach { (uid, sessions) ->
                val labels = packageManager.getPackagesForUid(uid)
                    ?.filter { it != packageName }
                    ?.joinToString()
                    ?.ifBlank { null }
                    ?: "تطبيق آخر"
                val ids = sessions.map { it.sessionId }.toSet()
                val pump = pumps[uid]
                if (pump == null) {
                    val created = SourcePump(uid, labels, ids)
                    pumps[uid] = created
                    created.job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) { runSource(created) }
                    created.job?.start()
                } else {
                    pump.sessionIds = ids
                }
            }
            val current = pumps.values.map { it.displayName to it.message }
            sources.value = current
            if (current.isEmpty()) state.value = "لا توجد جلسة تشغيل نشطة؛ شغّل الصوت في تطبيق آخر."
            delay(1_000)
        }
    }

    private suspend fun runSource(source: SourcePump) {
        var recorder: AudioRecord? = null
        var track: AudioTrack? = null
        var engine: NativeEngine? = null
        source.engine = null
        var lastSoundAt = 0L
        var lastReportAt = 0L
        val muted = LinkedHashMap<Int, DynamicsProcessing>()
        val captureConfig = try {
            val mp = projection ?: return
            AudioPlaybackCaptureConfiguration.Builder(mp)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .addMatchingUid(source.uid)
                .excludeUid(Process.myUid())
                .build()
        } catch (t: Throwable) {
            source.message = "تعذر إعداد الالتقاط؛ الصوت الأصلي لم يُكتم."
            return
        }

        try {
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()
            val minBytes = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(BLOCK_SAMPLES * 2)
            recorder = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(minBytes * 2, BLOCK_SAMPLES * 8))
                .setAudioPlaybackCaptureConfig(captureConfig)
                .build()
            source.recorder = recorder
            recorder.startRecording()

            val shorts = ShortArray(BLOCK_SAMPLES)
            val floats = FloatArray(BLOCK_SAMPLES)
            while (scope.isActive && source.job?.isActive == true && !source.stopping) {
                val n = recorder.read(shorts, 0, shorts.size, AudioRecord.READ_BLOCKING)
                if (source.job?.isActive != true || source.stopping) break
                if (n <= 0) {
                    source.message = "تعذر قراءة الصوت؛ الأصل لم يُكتم."
                    delay(20)
                    continue
                }
                val count = n - (n % CHANNELS)
                val rms = rms(shorts, count)
                val now = android.os.SystemClock.elapsedRealtime()

                if (rms >= CAPTURE_THRESHOLD) {
                    lastSoundAt = now
                    if (muted.isEmpty()) {
                        try {
                            if (track == null) {
                                val outputFormat = AudioFormat.Builder()
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setSampleRate(SAMPLE_RATE)
                                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                                    .build()
                                track = AudioTrack.Builder()
                                    .setAudioAttributes(
                                        AudioAttributes.Builder()
                                            .setUsage(AudioAttributes.USAGE_MEDIA)
                                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                            .build()
                                    )
                                    .setAudioFormat(outputFormat)
                                    .setBufferSizeInBytes(BLOCK_SAMPLES * 8)
                                    .setTransferMode(AudioTrack.MODE_STREAM)
                                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                                    .build()
                                source.track = track
                            }
                            if (engine == null) {
                                engine = NativeEngine().also {
                                    it.prepare(SAMPLE_RATE)
                                    it.applyAll(SoniqRuntime.settings.value.with(P.MASTER, 1f))
                                }
                                source.installEngine(engine)
                            }
                            val ids = source.sessionIds
                            val attached = attachMute(ids)
                            if (source.stopping) {
                                attached.values.forEach { it.release() }
                                break
                            }
                            if (attached.size != ids.size || ids.isEmpty()) {
                                attached.values.forEach { it.release() }
                                source.message = "الصوت قابل للالتقاط لكن كتم الجلسة غير متاح؛ أبقينا الأصل مسموعًا."
                                continue
                            }
                            muted.putAll(attached)
                            source.muteEffects.putAll(attached)
                            track.play()
                        } catch (t: Throwable) {
                            releaseMutes(source, muted)
                            source.message = "تعذر تهيئة المعالجة؛ أعدنا الصوت الأصلي: ${t.message ?: t.javaClass.simpleName}"
                            releaseOutput(source)
                            track = null
                            engine = null
                            continue
                        }
                    }

                    val activeIds = source.sessionIds
                    (muted.keys - activeIds).forEach { id ->
                        muted.remove(id)?.let {
                            source.muteEffects.remove(id)
                            it.release()
                        }
                    }
                    val newIds = activeIds - muted.keys
                    if (newIds.isNotEmpty()) {
                        val attached = attachMute(newIds)
                        if (source.stopping) {
                            attached.values.forEach { it.release() }
                            break
                        }
                        if (attached.size != newIds.size) {
                            attached.values.forEach { it.release() }
                            releaseMutes(source, muted)
                            releaseOutput(source)
                            track = null
                            engine = null
                            source.message = "تغيّرت جلسة الصوت ولم يمكن كتمها؛ الأصل سيظل مسموعًا."
                            continue
                        }
                        muted.putAll(attached)
                        source.muteEffects.putAll(attached)
                    }

                    val dsp = engine
                    val output = track
                    if (dsp != null && output != null) {
                        for (i in 0 until count) floats[i] = shorts[i] / 32768f
                        dsp.process(floats, count / CHANNELS)
                        for (i in 0 until count) shorts[i] =
                            (floats[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                        val written = output.write(shorts, 0, count, AudioTrack.WRITE_BLOCKING)
                        if (written < 0) throw IOException("AudioTrack.write returned $written")
                        source.message = "يُعالج الصوت الحي؛ الجلسات الملتقطة مكتومة."
                    }
                } else if (muted.isNotEmpty() && now - lastSoundAt > SILENCE_RELEASE_MS) {
                    releaseMutes(source, muted)
                    releaseOutput(source)
                    track = null
                    engine = null
                    source.message = "لا توجد عينات قابلة للالتقاط؛ أُعيد الصوت الأصلي ولن يُعاد تشغيله."
                } else if (muted.isEmpty() && now - lastReportAt > STATUS_INTERVAL_MS) {
                    source.message = "لا تصل عينات لهذا التطبيق (قد يمنع الالتقاط)؛ الأصل يظل مسموعًا."
                    lastReportAt = now
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            source.message = "توقفت المعالجة؛ أُعيد الصوت الأصلي: ${t.message ?: t.javaClass.simpleName}"
        } finally {
            releaseMutes(source, muted)
            releaseOutput(source)
            try { recorder?.stop() } catch (_: RuntimeException) {}
            recorder?.release()
            source.recorder = null
        }
    }

    private fun releaseMutes(source: SourcePump, muted: MutableMap<Int, DynamicsProcessing>) {
        muted.toList().forEach { (id, effect) ->
            source.muteEffects.remove(id)
            try { effect.release() } catch (_: RuntimeException) {}
        }
        muted.clear()
    }

    private fun releaseOutput(source: SourcePump) {
        val output = source.track
        source.track = null
        try { output?.stop() } catch (_: RuntimeException) {}
        output?.release()
        source.releaseEngine()
    }

    private fun attachMute(sessionIds: Set<Int>): Map<Int, DynamicsProcessing> {
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            CHANNELS,
            false, 0, false, 0, false, 0, false
        ).build()
        val effects = LinkedHashMap<Int, DynamicsProcessing>()
        for (sessionId in sessionIds) {
            try {
                val effect = DynamicsProcessing(0, sessionId, config)
                effect.setInputGainAllChannelsTo(MUTE_GAIN_DB)
                effect.enabled = true
                if (effect.enabled) effects[sessionId] = effect else effect.release()
            } catch (_: RuntimeException) {
                effects.remove(sessionId)?.release()
            }
        }
        return effects
    }

    private fun rms(pcm: ShortArray, count: Int): Double {
        if (count <= 0) return 0.0
        var sum = 0.0
        for (i in 0 until count) {
            val sample = pcm[i] / 32768.0
            sum += sample * sample
        }
        return sqrt(sum / count)
    }

    private fun readPlaybackSessions(): List<PlaybackSession> {
        if (checkSelfPermission(DUMP_PERMISSION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("DUMP permission is not granted")
        }
        val outputFile = File.createTempFile("soniq-audio-", ".txt", cacheDir)
        try {
            val process = ProcessBuilder("dumpsys", "audio")
                .redirectErrorStream(true)
                .redirectOutput(outputFile)
                .start()
            if (!process.waitFor(4, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                throw IOException("dumpsys audio timed out")
            }
            if (process.exitValue() != 0) throw IOException("dumpsys audio exited with ${process.exitValue()}")
            return parsePlaybackSessions(outputFile.readText())
        } finally {
            outputFile.delete()
        }
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "SONIQ system-wide mode", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("SONIQ system-wide mode")
            .setContentText("Processing only apps whose audio can be captured")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private inner class SourcePump(
        val uid: Int,
        val displayName: String,
        initialIds: Set<Int>
    ) {
        @Volatile var sessionIds: Set<Int> = initialIds
        @Volatile var message: String = "بانتظار عينات صوت؛ لن يُكتم التطبيق قبل التقاط صوته."
        @Volatile var engine: NativeEngine? = null
        @Volatile var job: Job? = null
        @Volatile var recorder: AudioRecord? = null
        @Volatile var track: AudioTrack? = null
        @Volatile var stopping: Boolean = false
        val muteEffects = ConcurrentHashMap<Int, DynamicsProcessing>()
        private val engineLock = Any()

        fun applySettings(settings: Settings) {
            synchronized(engineLock) { engine?.applyAll(settings) }
        }

        fun installEngine(value: NativeEngine?) {
            synchronized(engineLock) {
                engine?.release()
                engine = value
            }
        }

        fun releaseEngine() {
            synchronized(engineLock) {
                engine?.release()
                engine = null
            }
        }

        fun stop() {
            stopping = true
            job?.cancel()
            muteEffects.values.toList().forEach { try { it.release() } catch (_: RuntimeException) {} }
            muteEffects.clear()
            try { recorder?.stop() } catch (_: RuntimeException) {}
            try { track?.pause(); track?.flush() } catch (_: RuntimeException) {}
        }
    }

    private data class PlaybackSession(val uid: Int, val sessionId: Int)

    companion object {
        private const val CHANNEL = "soniq_system_wide"
        private const val NOTIFICATION_ID = 2010
        private const val ACTION_START = "com.soniq.app.SYSTEM_WIDE_START"
        private const val ACTION_STOP = "com.soniq.app.SYSTEM_WIDE_STOP"
        private const val DUMP_PERMISSION = "android.permission.DUMP"
        private const val EXTRA_RESULT_CODE = "projection_result_code"
        private const val EXTRA_RESULT_DATA = "projection_result_data"
        private const val SAMPLE_RATE = 48_000
        private const val CHANNELS = 2
        private const val BLOCK_SAMPLES = 480 * CHANNELS
        private const val CAPTURE_THRESHOLD = 0.0001
        private const val MUTE_GAIN_DB = -96f
        private const val SILENCE_RELEASE_MS = 700
        private const val STATUS_INTERVAL_MS = 2_000

        val running = MutableStateFlow(false)
        val state = MutableStateFlow("متوقف")
        val sources = MutableStateFlow<List<Pair<String, String>>>(emptyList())

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, SystemWideService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, SystemWideService::class.java).setAction(ACTION_STOP))
        }

        private fun parsePlaybackSessions(dump: String): List<PlaybackSession> {
            val blocks = ArrayList<String>()
            val current = StringBuilder()
            val header = Regex("""(?i)(?:AudioPlaybackConfiguration.*\bpiid\b|\bpiid\s*[:=])""")
            for (line in dump.lineSequence()) {
                if (header.containsMatchIn(line)) {
                    if (current.isNotEmpty()) blocks += current.toString()
                    current.setLength(0)
                }
                if (current.isNotEmpty() || header.containsMatchIn(line)) current.append(line).append('\n')
            }
            if (current.isNotEmpty()) blocks += current.toString()

            val uidPattern = Regex("""(?i)(?:u/pid|uid(?:/pid)?)\s*[:=]\s*(\d+)""")
            val sessionPattern = Regex("""(?i)session(?:\s*id)?\s*[:=]\s*(\d+)""")
            val statePattern = Regex("""(?i)\bstate\s*[:=]\s*([a-z_]+)""")
            return blocks.mapNotNull { block ->
                val uid = uidPattern.find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val session = sessionPattern.find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val playbackState = statePattern.find(block)?.groupValues?.getOrNull(1)?.lowercase()
                if (uid == null || session == null || session <= 0) null
                else if (playbackState != null && playbackState !in setOf("started", "playing", "active")) null
                else PlaybackSession(uid, session)
            }.distinct()
        }
    }
}
