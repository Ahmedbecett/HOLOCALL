package com.holocall.app.util

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Call sounds — Messenger-style:
 *  - INCOMING: the device's default ringtone (looping) + vibration pattern;
 *  - OUTGOING: ringback tone (same ringtone at loop, lower volume) while waiting.
 *
 * All failures are swallowed: a call must never crash because of sound.
 */
object CallTonePlayer {

    private var ringtone: Ringtone? = null
    private var outgoingPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null

    fun playIncoming(context: Context) {
        stopAll()
        runCatching {
            val uri: Uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            ringtone = RingtoneManager.getRingtone(context, uri)?.apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    isLooping = true
                }
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                play()
            }
            startVibration(context)
        }
    }

    fun playOutgoingRingback(context: Context) {
        stopAll()
        runCatching {
            val uri: Uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) ?: return
            outgoingPlayer = MediaPlayer().apply {
                setDataSource(context, uri)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                isLooping = true
                setVolume(0.35f, 0.35f) // subtle ringback, not a full ringtone
                prepare()
                start()
            }
        }
    }

    fun muteRingtone() {
        runCatching { ringtone?.volume = 0f }
        stopVibration()
    }

    fun stopAll() {
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching { outgoingPlayer?.stop(); outgoingPlayer?.release() }
        outgoingPlayer = null
        stopVibration()
    }

    private fun startVibration(context: Context) {
        runCatching {
            val v: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator = v
            val pattern = longArrayOf(0, 600, 400, 600, 1200)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(pattern, 0)
            }
        }
    }

    private fun stopVibration() {
        runCatching { vibrator?.cancel() }
        vibrator = null
    }
}
