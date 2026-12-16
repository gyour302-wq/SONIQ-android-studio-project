package com.soniq.app.audio

import android.media.AudioDeviceInfo
import android.media.AudioManager

data class OutDevice(val id: Int, val type: String, val name: String, val wired: Boolean, val bluetooth: Boolean, val usb: Boolean)

object Route {
    fun typeName(t: Int): String = when (t) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Built-in speaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headphones"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headset"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB audio"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO (call)"
        AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        26 -> "Bluetooth LE"   // TYPE_BLE_HEADSET (API 31)
        27 -> "Bluetooth LE speaker"
        else -> "Other ($t)"
    }

    fun outputs(am: AudioManager): List<OutDevice> =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map {
            val bt = it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == 26 || it.type == 27
            val wired = it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
            val usb = it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            OutDevice(it.id, typeName(it.type), it.productName?.toString() ?: "", wired, bt, usb)
        }

    /** Short human summary of the most specific active route (external beats built-in). */
    fun summary(devs: List<OutDevice>): String {
        val d = devs.firstOrNull { it.bluetooth && !it.type.contains("SCO") } ?: devs.firstOrNull { it.wired }
            ?: devs.firstOrNull { it.usb } ?: devs.firstOrNull { it.type == "Built-in speaker" } ?: devs.firstOrNull()
        return d?.let { if (it.name.isNotBlank() && it.name != "null") "${it.type} (${it.name})" else it.type } ?: "No output"
    }
}
