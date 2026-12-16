package com.soniq.app

import android.app.Application
import android.content.Context
import android.media.AudioManager
import com.soniq.app.audio.NativeEngine
import com.soniq.app.audio.OutDevice
import com.soniq.app.audio.P
import com.soniq.app.audio.PlatformEffects
import com.soniq.app.audio.PlayerController
import com.soniq.app.audio.Preset
import com.soniq.app.audio.Route
import com.soniq.app.audio.Settings
import com.soniq.app.data.Prefs
import com.soniq.app.service.SoniqService
import kotlinx.coroutines.flow.MutableStateFlow

/** Process-wide owner of the engine, player, platform effects and the user's effect settings. */
object SoniqRuntime {
    lateinit var app: Application
        private set
    lateinit var prefs: Prefs
        private set
    val engine by lazy { NativeEngine() }
    val platform = PlatformEffects()
    val player by lazy { PlayerController(app, engine) }

    val settings = MutableStateFlow(Settings())
    val presetName = MutableStateFlow<String?>(null)
    val customPresets = MutableStateFlow<List<Preset>>(emptyList())
    val outputs = MutableStateFlow<List<OutDevice>>(emptyList())
    val serviceRunning = MutableStateFlow(false)

    private var inited = false

    @Synchronized
    fun init(application: Application) {
        if (inited) return
        inited = true
        app = application
        prefs = Prefs(application)
        val s = prefs.loadSettings().with(P.MASTER, if (prefs.masterWanted) 1f else 0f)
        settings.value = s
        presetName.value = prefs.loadPresetName()
        customPresets.value = prefs.loadCustomPresets()
        engine.applyAll(s)
        platform.applyAll(s, s.on(P.MASTER))
        outputs.value = Route.outputs(application.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
    }

    fun ensureInit(ctx: Context) = init(ctx.applicationContext as Application)

    val masterOn: Boolean get() = settings.value.on(P.MASTER)

    /** Replace all settings (preset load). */
    fun applySettings(new: Settings, preset: String?) {
        val old = settings.value
        settings.value = new
        presetName.value = preset
        for (i in 0 until P.COUNT) if (old[i] != new[i]) engine.setParam(i, new[i])
        platform.applyAll(new, new.on(P.MASTER))
        prefs.saveSettings(new)
        prefs.savePresetName(preset)
    }

    /** Change a single parameter. Any manual change makes the preset "Custom". */
    fun set(id: Int, v: Float) {
        val old = settings.value
        if (old[id] == v) return
        val new = old.with(id, v)
        settings.value = new
        engine.setParam(id, v)
        platform.applyAll(new, new.on(P.MASTER))
        prefs.saveSettings(new)
        if (id != P.MASTER && id != P.OUTPUT_GAIN_DB && presetName.value != null) {
            presetName.value = null; prefs.savePresetName(null)
        }
    }

    /** [keepService]: true when called from the service itself (notification action) so the notification stays. */
    fun setMaster(on: Boolean, keepService: Boolean = false) {
        prefs.masterWanted = on
        set(P.MASTER, if (on) 1f else 0f)
        if (on) SoniqService.start(app) else if (!keepService && !engine.isPlaying()) SoniqService.stop(app)
    }

    fun saveCustomPreset(name: String) {
        val p = Preset(name, "Custom preset", settings.value.v.copyOf(), builtIn = false)
        val list = customPresets.value.filter { it.name != name } + p
        customPresets.value = list
        prefs.saveCustomPresets(list)
        presetName.value = name; prefs.savePresetName(name)
    }

    fun deleteCustomPreset(name: String) {
        val list = customPresets.value.filter { it.name != name }
        customPresets.value = list
        prefs.saveCustomPresets(list)
    }

    fun onSessionOpen(sessionId: Int, pkg: String) = platform.onOpen(sessionId, pkg, settings.value, masterOn)
    fun onSessionClose(sessionId: Int, pkg: String) = platform.onClose(sessionId, pkg)

    fun refreshOutputs() {
        val refreshed = Route.outputs(app.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
        if (outputs.value != refreshed) {
            outputs.value = refreshed
            platform.onOutputChanged(settings.value, masterOn)
        }
    }
}
