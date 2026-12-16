package com.soniq.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.soniq.app.MainActivity
import com.soniq.app.R
import com.soniq.app.SoniqRuntime
import com.soniq.app.audio.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps SONIQ alive while enabled: holds the persistent notification with quick
 * actions, tracks output device changes (wired, Bluetooth, USB) and keeps platform effects attached
 * for other apps' audio sessions. START_STICKY lets Android restart it after being killed.
 */
class SoniqService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var am: AudioManager
    private val handler = Handler(Looper.getMainLooper())

    private val deviceCb = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) { SoniqRuntime.refreshOutputs() }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) { SoniqRuntime.refreshOutputs() }
    }
    // Headphones unplugged / Bluetooth disconnected: pause SONIQ's player rather than blasting the speaker.
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) SoniqRuntime.player.pause()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        SoniqRuntime.ensureInit(this)
        am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createChannel()
        am.registerAudioDeviceCallback(deviceCb, handler)
        ContextCompat.registerReceiver(this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        SoniqRuntime.serviceRunning.value = true

        scope.launch {
            combine(SoniqRuntime.settings, SoniqRuntime.presetName, SoniqRuntime.outputs, SoniqRuntime.platform.sessions,
                SoniqRuntime.player.state) { s, p, o, sess, pl -> arrayOf(s, p, o, sess, pl) }
                .collect { getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification()) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        SoniqRuntime.ensureInit(this)   // also covers START_STICKY restarts with a null intent
        when (intent?.action) {
            ACTION_TOGGLE -> SoniqRuntime.setMaster(!SoniqRuntime.masterOn, keepService = true)
            ACTION_PLAYPAUSE -> SoniqRuntime.player.toggle()
            ACTION_STOP -> {
                SoniqRuntime.setMaster(false, keepService = true)
                SoniqRuntime.player.stop()
                SoniqRuntime.platform.releaseAll()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(NOTIF_ID, n)
        return START_STICKY
    }

    override fun onDestroy() {
        SoniqRuntime.serviceRunning.value = false
        try { am.unregisterAudioDeviceCallback(deviceCb) } catch (_: Exception) {}
        try { unregisterReceiver(noisyReceiver) } catch (_: Exception) {}
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun action(code: Int, label: String, act: String): NotificationCompat.Action {
        val pi = PendingIntent.getService(this, code, Intent(this, SoniqService::class.java).setAction(act),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Action.Builder(0, label, pi).build()
    }

    private fun buildNotification(): Notification {
        val on = SoniqRuntime.masterOn
        val sessions = SoniqRuntime.platform.sessions.value.count { it.sessionId > 0 }
        val route = Route.summary(SoniqRuntime.outputs.value)
        val preset = SoniqRuntime.presetName.value ?: "Custom"
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val playing = SoniqRuntime.player.state.value.playing
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (on) "SONIQ is ON - $preset" else "SONIQ is OFF")
            .setContentText("$route | $sessions app session${if (sessions == 1) "" else "s"} observed; processing unverified")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(action(1, if (on) "Turn off" else "Turn on", ACTION_TOGGLE))
            .addAction(action(2, if (playing) "Pause" else "Play", ACTION_PLAYPAUSE))
            .addAction(action(3, "Quit", ACTION_STOP))
            .build()
    }

    companion object {
        const val CHANNEL = "soniq_engine"
        const val NOTIF_ID = 1001
        const val ACTION_TOGGLE = "com.soniq.app.TOGGLE"
        const val ACTION_PLAYPAUSE = "com.soniq.app.PLAYPAUSE"
        const val ACTION_STOP = "com.soniq.app.STOP"

        /** Safe to call from the UI. Android 12 forbids starting foreground services from the background. */
        fun start(ctx: Context): Boolean = try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, SoniqService::class.java))
            true
        } catch (e: Exception) { false }

        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, SoniqService::class.java)) }
    }
}
