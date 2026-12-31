package com.tx24.spicyplayer.shade.system

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/** Where music sounds when it isn't from the phone itself. Asks Android's audio service: not for the main thread. */
internal object SoundOutput {
    /** The kinds that come over the air, by `AudioDeviceInfo.TYPE_*`: Bluetooth, hearing aids, and LE Audio's headsets and speakers. */
    private val AIR = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 23, 26, 27, 30, 33)
    private val WIRED = setOf(AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET)
    /** A screen or a dock on a cable, and a USB sound card. */
    private val CABLE = setOf(AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, 29, AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY)

    /** The name of what plays music right now, or null for the phone's own speaker. */
    fun name(audio: AudioManager?): String? {
        val devices = playing(audio)
        return devices.firstOrNull { it.type in AIR }?.named
            ?: "Headphones".takeIf { devices.any { it.type in WIRED } }
            ?: devices.firstOrNull { it.type in CABLE }?.let { it.named ?: "Cable" }
    }

    /** What's connected over Bluetooth to play sound, playing or not. */
    fun overAir(audio: AudioManager?): String? = connected(audio).firstOrNull { it.type in AIR }?.named

    /** Android 13 says where music goes; before that, what's connected is taken to be playing. */
    private fun playing(audio: AudioManager?): List<AudioDeviceInfo> =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) connected(audio)
        else runCatching { audio?.getAudioDevicesForAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()) }.getOrNull() ?: connected(audio)

    private fun connected(audio: AudioManager?): List<AudioDeviceInfo> = audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty().asList()

    private val AudioDeviceInfo.named: String? get() = productName?.toString()?.takeIf { it.isNotBlank() }
}
