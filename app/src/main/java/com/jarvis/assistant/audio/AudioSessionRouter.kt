package com.jarvis.assistant.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build

/**
 * Configures audio focus and routing. Uses full-bandwidth media routing in HD mode
 * (leaving AEC/NS active on the mic AudioRecord) and communication mode when HD Audio is off.
 */
class AudioSessionRouter(context: Context) {

    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var focusRequest: AudioFocusRequest? = null
    private var previousMode: Int = AudioManager.MODE_NORMAL
    private var usedCommMode: Boolean = false
    private var acquired = false

    fun acquire(hdAudio: Boolean = true) {
        if (acquired) return
        acquired = true
        previousMode = audioManager.mode

        val usage = if (hdAudio) {
            AudioAttributes.USAGE_MEDIA
        } else {
            AudioAttributes.USAGE_VOICE_COMMUNICATION
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { }
            .build()
        focusRequest = request
        audioManager.requestAudioFocus(request)

        if (hdAudio) {
            // Keep MODE_NORMAL so 24 kHz USAGE_MEDIA plays full-range instead of narrowband call EQ.
            usedCommMode = false
            audioManager.mode = AudioManager.MODE_NORMAL
        } else {
            usedCommMode = true
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            routeSpeakerIfNoHeadset()
        }
    }

    fun routeSpeakerIfNoHeadset() {
        val hasExternalHeadset = hasExternalOutputHeadset()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (hasExternalHeadset) {
                audioManager.clearCommunicationDevice()
            } else {
                val speaker = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                if (speaker != null) {
                    audioManager.setCommunicationDevice(speaker)
                }
            }
        } else {
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = !hasExternalHeadset
        }
    }

    fun release() {
        if (!acquired) return
        acquired = false

        if (usedCommMode) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { audioManager.clearCommunicationDevice() }
            } else {
                @Suppress("DEPRECATION")
                runCatching { audioManager.isSpeakerphoneOn = false }
            }
            usedCommMode = false
        }

        runCatching { audioManager.mode = previousMode }
        focusRequest?.let { req ->
            runCatching { audioManager.abandonAudioFocusRequest(req) }
        }
        focusRequest = null
    }

    private fun hasExternalOutputHeadset(): Boolean {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { device ->
            when (device.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> true
                else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    device.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
        }
    }
}
