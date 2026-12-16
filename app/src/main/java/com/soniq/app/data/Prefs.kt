package com.soniq.app.data

import android.content.Context
import com.soniq.app.audio.P
import com.soniq.app.audio.Preset
import com.soniq.app.audio.Settings
import org.json.JSONArray
import org.json.JSONObject

/** Persists the last effect settings, custom presets and app options in SharedPreferences. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("soniq", Context.MODE_PRIVATE)

    fun loadSettings(): Settings {
        val s = sp.getString("settings", null) ?: return Settings()
        return try {
            val arr = JSONArray(s)
            val v = Settings.defaults()
            for (i in 0 until minOf(arr.length(), P.COUNT)) v[i] = arr.getDouble(i).toFloat()
            Settings(v)
        } catch (e: Exception) { Settings() }
    }

    fun saveSettings(s: Settings) {
        val arr = JSONArray(); s.v.forEach { arr.put(it.toDouble()) }
        sp.edit().putString("settings", arr.toString()).apply()
    }

    fun loadPresetName(): String? = sp.getString("preset_name", null)
    fun savePresetName(n: String?) { sp.edit().putString("preset_name", n).apply() }

    fun loadCustomPresets(): List<Preset> {
        val s = sp.getString("custom_presets", null) ?: return emptyList()
        return try {
            val arr = JSONArray(s)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                val va = o.getJSONArray("values")
                val v = Settings.defaults()
                for (i in 0 until minOf(va.length(), P.COUNT)) v[i] = va.getDouble(i).toFloat()
                Preset(o.getString("name"), "Custom preset", v, builtIn = false)
            }
        } catch (e: Exception) { emptyList() }
    }

    fun saveCustomPresets(list: List<Preset>) {
        val arr = JSONArray()
        list.forEach { p ->
            val va = JSONArray(); p.values.forEach { va.put(it.toDouble()) }
            arr.put(JSONObject().put("name", p.name).put("values", va))
        }
        sp.edit().putString("custom_presets", arr.toString()).apply()
    }

    var masterWanted: Boolean
        get() = sp.getBoolean("master", false)
        set(v) { sp.edit().putBoolean("master", v).apply() }

    var tryGlobalSession: Boolean
        get() = sp.getBoolean("global_session", false)
        set(v) { sp.edit().putBoolean("global_session", v).apply() }
}
