package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import android.os.Build
import com.example.capture.CaptureStore
import com.example.capture.FeedbackHelper
import com.example.data.SettingsRepository
import com.example.overlay.FloatingPreviewManager
import com.example.overlay.ScrollingOverlayManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class ScreenshotsApp : Application() {

    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var feedbackHelper: FeedbackHelper
        private set

    lateinit var floatingPreviewManager: FloatingPreviewManager
        private set

    lateinit var scrollingOverlayManager: ScrollingOverlayManager
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        settingsRepository = SettingsRepository(applicationContext)
        feedbackHelper = FeedbackHelper(applicationContext)
        floatingPreviewManager = FloatingPreviewManager(applicationContext, feedbackHelper)
        scrollingOverlayManager = ScrollingOverlayManager(applicationContext)
        createNotificationChannel()
    }

    /**
     * Reclaims non-essential idle RAM under Android memory pressure without interrupting
     * background Quick Settings tile or Accessibility capture readiness.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            CaptureStore.clearInAppPreview()
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            feedbackHelper.trimAudio()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        CaptureStore.clearInAppPreview()
        feedbackHelper.trimAudio()
    }

    override fun onTerminate() {
        floatingPreviewManager.dismissImmediate()
        scrollingOverlayManager.hide()
        feedbackHelper.release()
        super.onTerminate()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_CAPTURE,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
                setSound(null, null)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_CAPTURE = "screenshot_capture_channel"

        @Volatile
        lateinit var instance: ScreenshotsApp
            private set
    }
}
