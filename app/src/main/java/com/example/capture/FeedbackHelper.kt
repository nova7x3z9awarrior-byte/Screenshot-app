package com.example.capture

import android.content.Context
import android.media.AudioManager
import android.media.MediaActionSound
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

class FeedbackHelper(private val context: Context) {

    private var shutterSound: MediaActionSound? = null

    @Volatile
    private var shutterLoaded: Boolean = false

    init {
        preloadShutterSound()
    }

    private fun preloadShutterSound() {
        if (shutterSound != null) return
        runCatching {
            val sound = MediaActionSound()
            sound.load(MediaActionSound.SHUTTER_CLICK)
            shutterSound = sound
            shutterLoaded = true
        }
    }

    fun playShutterSound(enabled: Boolean) {
        if (!enabled) return
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager?.ringerMode == AudioManager.RINGER_MODE_SILENT) return
        runCatching {
            val sound = shutterSound ?: run {
                preloadShutterSound()
                shutterSound
            } ?: return@runCatching
            if (!shutterLoaded) {
                sound.load(MediaActionSound.SHUTTER_CLICK)
                shutterLoaded = true
            }
            sound.play(MediaActionSound.SHUTTER_CLICK)
        }
    }

    fun vibrateCapture(enabled: Boolean) {
        if (!enabled) return
        vibrate(durationMs = 28L, amplitude = 160)
    }

    fun vibrateTick(enabled: Boolean) {
        if (!enabled) return
        vibrate(durationMs = 14L, amplitude = 90)
    }

    fun vibrateDelete(enabled: Boolean) {
        if (!enabled) return
        vibrate(durationMs = 42L, amplitude = 220)
    }

    private fun vibrate(durationMs: Long, amplitude: Int) {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        }
    }

    fun release() {
        shutterLoaded = false
        runCatching { shutterSound?.release() }
        shutterSound = null
    }
}
