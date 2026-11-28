package com.resonix.player.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What kind of output the music is going to. Decides which fidelity measures apply. */
enum class RouteKind(val label: String) {
    USB_DAC("USB DAC"),
    WIRED("AUX"),
    BLUETOOTH("Bluetooth"),
    HDMI("HDMI"),
    SPEAKER("Speaker"),
    OTHER("Output"),
}

/** The output device music is routed to right now, and what it says it can do. */
data class OutputRoute(
    val kind: RouteKind = RouteKind.SPEAKER,
    /** AudioDeviceInfo id (0 = unknown). */
    val deviceId: Int = 0,
    /** AudioDeviceInfo.TYPE_*, used for Android's volume curves. */
    val deviceType: Int = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
    val name: String = "",
    /** Rates the device accepts; empty = it did not say (treated as "anything"). */
    val sampleRates: List<Int> = emptyList(),
    /** Android 14+: how many bit-perfect formats the device offers (0 = none / not supported). */
    val bitPerfectFormats: Int = 0,
) {
    val maxSampleRateHz: Int get() = sampleRates.maxOrNull() ?: 0
}

/** One output the person can switch to from the Output button on Now Playing. */
data class OutputDevice(
    /** AudioDeviceInfo id. */
    val id: Int,
    val kind: RouteKind,
    /** What the device calls itself (empty for the phone's own speaker, which only has a model name). */
    val name: String,
    /** Highest rate the device says it accepts; 0 = it did not say. */
    val maxSampleRateHz: Int,
    /** This is where Android sends music when nothing has been picked. */
    val isSystemDefault: Boolean,
)

/**
 * Watches Android's audio routing. One instance for the whole process: the service reads it to plan
 * each song, the Settings screen to show what is connected.
 */
class AudioRouteMonitor private constructor(context: Context) {

    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)

    private val _route = MutableStateFlow(OutputRoute())
    val route: StateFlow<OutputRoute> = _route.asStateFlow()

    private val _devices = MutableStateFlow<List<OutputDevice>>(emptyList())

    /** The outputs that can be picked right now (speaker, AUX, USB, Bluetooth, HDMI), in a steady order. */
    val devices: StateFlow<List<OutputDevice>> = _devices.asStateFlow()

    private val _preferredId = MutableStateFlow(0)

    /** The output the person picked (an AudioDeviceInfo id), or 0 while Android decides. */
    val preferredId: StateFlow<Int> = _preferredId.asStateFlow()

    val preferredDeviceId: Int get() = _preferredId.value

    /** The device's own mixer rate (what Android resamples everything to unless told otherwise). */
    val nativeSampleRateHz: Int =
        audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()?.takeIf { it > 0 } ?: 48_000

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            // Something new was plugged in or connected: that is almost always the one wanted, so a pick
            // made earlier is let go and Android's own choice (the new device) takes over.
            if (addedDevices?.any { isSelectable(it) } == true) _preferredId.value = 0
            refresh()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            if (removedDevices?.any { it.id == _preferredId.value } == true) _preferredId.value = 0
            refresh()
        }
    }

    init {
        publish(compute())
        audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
    }

    fun refresh() {
        publish(compute())
    }

    /**
     * Sends the music to the output with [id] (an AudioDeviceInfo id from [devices]); 0 hands the choice
     * back to Android. An id that is not an output any more counts as 0.
     */
    fun select(id: Int) {
        val valid = id <= 0 || audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any { it.isSink && it.id == id && isSelectable(it) }
        _preferredId.value = if (valid) maxOf(id, 0) else 0
        refresh()
    }

    fun findDevice(id: Int): AudioDeviceInfo? =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.id == id }

    private class Snapshot(val route: OutputRoute, val devices: List<OutputDevice>)

    private fun publish(snapshot: Snapshot) {
        if (snapshot.route != _route.value) _route.value = snapshot.route
        if (snapshot.devices != _devices.value) _devices.value = snapshot.devices
    }

    private fun compute(): Snapshot {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.isSink }

        // Where Android itself would send music right now.
        var systemChoice: AudioDeviceInfo? = null
        if (Build.VERSION.SDK_INT >= 33) {
            systemChoice = try {
                audioManager.getAudioDevicesForAttributes(MEDIA_ATTRIBUTES).firstOrNull()
            } catch (e: Exception) {
                null
            }
        }
        if (systemChoice == null) {
            systemChoice = outputs
                .filter { classify(it.type) != RouteKind.OTHER }
                .minByOrNull { priority(classify(it.type)) }
                ?: outputs.firstOrNull()
        }

        // ...unless the person picked another one (and it is still there).
        val pickedId = _preferredId.value
        val picked = if (pickedId > 0) outputs.firstOrNull { it.id == pickedId } else null
        if (pickedId > 0 && picked == null) _preferredId.value = 0
        val chosen = picked ?: systemChoice

        val devices = outputs
            .filter { isSelectable(it) }
            .map { d ->
                OutputDevice(
                    id = d.id,
                    kind = classify(d.type),
                    name = d.productName?.toString().orEmpty(),
                    maxSampleRateHz = d.sampleRates.maxOrNull() ?: 0,
                    isSystemDefault = d.id == systemChoice?.id,
                )
            }
            .sortedWith(compareBy<OutputDevice> { priority(it.kind) }.thenBy { it.name })

        if (chosen == null) return Snapshot(OutputRoute(kind = RouteKind.SPEAKER), devices)

        val kind = classify(chosen.type)
        var bitPerfectFormats = 0
        if (kind == RouteKind.USB_DAC && Build.VERSION.SDK_INT >= 34) {
            bitPerfectFormats = try {
                audioManager.getSupportedMixerAttributes(chosen)
                    .count { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
            } catch (e: Exception) {
                0
            }
        }
        val route = OutputRoute(
            kind = kind,
            deviceId = chosen.id,
            deviceType = chosen.type,
            name = chosen.productName?.toString().orEmpty(),
            sampleRates = chosen.sampleRates.filter { it > 0 }.sorted(),
            bitPerfectFormats = bitPerfectFormats,
        )
        return Snapshot(route, devices)
    }

    companion object {
        private val MEDIA_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        @Volatile
        private var instance: AudioRouteMonitor? = null

        fun get(context: Context): AudioRouteMonitor =
            instance ?: synchronized(this) {
                instance ?: AudioRouteMonitor(context).also { instance = it }
            }

        /**
         * Outputs worth offering as a choice: the phone's speaker, wired headphones / line out, USB audio,
         * Bluetooth, HDMI. Not the earpiece, call-audio (SCO) links or other plumbing.
         */
        fun isSelectable(d: AudioDeviceInfo): Boolean = d.isSink && when (d.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC,
            26, /* TYPE_BLE_HEADSET */
            27, /* TYPE_BLE_SPEAKER */
            29 /* TYPE_HDMI_EARC */ -> true

            else -> false
        }

        /** AudioDeviceInfo.TYPE_* → what it means for sound quality. */
        fun classify(type: Int): RouteKind = when (type) {
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET -> RouteKind.USB_DAC

            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL -> RouteKind.WIRED

            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_HEARING_AID,
            26, /* TYPE_BLE_HEADSET */
            27, /* TYPE_BLE_SPEAKER */
            30 /* TYPE_BLE_BROADCAST */ -> RouteKind.BLUETOOTH

            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC,
            29 /* TYPE_HDMI_EARC */ -> RouteKind.HDMI

            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            24 /* TYPE_BUILTIN_SPEAKER_SAFE */ -> RouteKind.SPEAKER

            else -> RouteKind.OTHER
        }

        private fun priority(kind: RouteKind): Int = when (kind) {
            RouteKind.USB_DAC -> 0
            RouteKind.WIRED -> 1
            RouteKind.BLUETOOTH -> 2
            RouteKind.HDMI -> 3
            RouteKind.SPEAKER -> 4
            RouteKind.OTHER -> 5
        }
    }
}
