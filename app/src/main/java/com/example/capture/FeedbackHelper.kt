package com.example.capture

import android.content.Context
import android.media.AudioManager
import android.media.MediaActionSound
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Ultra-lightweight shutter sound & haptic helper:
 * - Audio engine (MediaActionSound) is allocated lazily and released on background memory trim
 *   so zero SoundPool threads sit idle when the phone is sleeping.
 * - Vibrator & AudioManager services are cached once instead of looked up per gesture/tick.
 */
class FeedbackHelper(private val context: Context) {

    @Volatile
    private var shutterSound: MediaActionSound? = null

    private val audioManager: AudioManager? by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    private val vibrator: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                ?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }?.takeIf { it.hasVibrator() }
    }

    /**
     * Optional warm-up called when the user opens the app UI or partial capture screen.
     */
    fun preloadIfEnabled(enabled: Boolean) {
        if (!enabled || shutterSound != null) return
        ensureShutterLoaded()
    }

    private fun ensureShutterLoaded(): MediaActionSound? {
        shutterSound?.let { return it }
        return synchronized(this) {
            shutterSound?.let { return@synchronized it }
            runCatching {
                MediaActionSound().also { sound ->
                    sound.load(MediaActionSound.SHUTTER_CLICK)
                    shutterSound = sound
                }
            }.getOrNull()
        }
    }

    fun playShutterSound(enabled: Boolean) {
        if (!enabled) return
        if (audioManager?.ringerMode == AudioManager.RINGER_MODE_SILENT) return
        runCatching {
            ensureShutterLoaded()?.play(MediaActionSound.SHUTTER_CLICK)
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
        val vib = vibrator ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(durationMs)
            }
        }
    }

    /**
     * Releases idle SoundPool memory when Android trims background apps.
     * Automatically reloads transparently on the next screenshot.
     */
    fun trimAudio() {
        synchronized(this) {
            runCatching { shutterSound?.release() }
            shutterSound = null
        }
    }

    fun release() {
        trimAudio()
    }
}
