package com.soniq.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import com.soniq.app.SoniqRuntime

/**
 * Receives the Android audio-effect session contract broadcasts. Apps that implement it (support varies:
 * Spotify and many players do, others do not) announce the audio session id of their player here, which
 * is the only way a normal app can attach AudioEffects to another app's audio.
 */
class AudioSessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SoniqRuntime.ensureInit(context)
        val sid = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
        val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME) ?: "unknown"
        when (intent.action) {
            AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                SoniqRuntime.onSessionOpen(sid, pkg)
                if (SoniqRuntime.prefs.masterWanted) SoniqService.start(context)  // may be refused in background; harmless
            }
            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> SoniqRuntime.onSessionClose(sid, pkg)
        }
    }
}
