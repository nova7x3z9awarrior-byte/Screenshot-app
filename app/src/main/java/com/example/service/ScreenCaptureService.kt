package com.example.service

import android.app.Activity
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.ScreenshotsApp
import com.example.capture.BitmapStitcher
import com.example.capture.CaptureStore
import com.example.capture.MediaStoreHelper
import com.example.capture.PartialCaptureActivity
import com.example.capture.SystemBarsHelper
import com.example.data.ScreenshotAction
import com.example.data.ScrollingStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground Service (type: mediaProjection) with:
 * - Safe Android 14+ foreground validation & SecurityException protection.
 * - Thread-safe teardown strictly synchronized on the main thread (zero callback races).
 * - Single-frame Full/Partial capture AND genuine API 24–29 Scrolling Screenshot loop
 *   paired with AccessibilityService.dispatchScrollUpGesture().
 */
class ScreenCaptureService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    @Volatile
    private var isStopping = false

    @Volatile
    private var frameCaptured = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            mainHandler.post { cleanupAndStop() }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        val action = ScreenshotAction.fromKey(intent?.getStringExtra(EXTRA_ACTION_KEY))

        // Validate projection grant BEFORE starting foreground service (Android 14+ requirement)
        if (resultCode != Activity.RESULT_OK || resultData == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!startForegroundSafe()) {
            Toast.makeText(this, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
            stopSelf()
            return START_NOT_STICKY
        }

        val projectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = try {
            projectionManager.getMediaProjection(resultCode, resultData)
        } catch (_: Exception) {
            null
        }
        if (projection == null) {
            Toast.makeText(this, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
            cleanupAndStop()
            return START_NOT_STICKY
        }

        mediaProjection = projection
        isStopping = false
        frameCaptured = false

        val thread = HandlerThread("ScreenCaptureThread").also { it.start() }
        captureThread = thread
        captureHandler = Handler(thread.looper)

        projection.registerCallback(projectionCallback, captureHandler)

        val (width, height, densityDpi) = getRealDisplayMetrics()
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        ScreenshotsApp.instance.floatingPreviewManager.hideForCapture()

        if (action == ScreenshotAction.SCROLLING) {
            startScrollingWithProjection(projection, reader, width, height, densityDpi)
            return START_NOT_STICKY
        }

        // Single-frame Full-Screen or Partial capture
        captureHandler?.postDelayed({
            if (isStopping) return@postDelayed
            try {
                virtualDisplay = projection.createVirtualDisplay(
                    "ScreenshotVirtualDisplay",
                    width,
                    height,
                    densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface,
                    null,
                    captureHandler,
                )
            } catch (_: Exception) {
                mainHandler.post {
                    Toast.makeText(this, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
                    cleanupAndStop()
                }
            }
        }, 280L)

        reader.setOnImageAvailableListener({ ir ->
            if (isStopping || frameCaptured) return@setOnImageAvailableListener
            val image = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            frameCaptured = true

            val bitmap = imageToBitmap(image)
            mainHandler.post {
                if (isStopping) {
                    bitmap?.let { if (!it.isRecycled) it.recycle() }
                    return@post
                }
                serviceScope.launch {
                    handleSingleCapturedBitmap(bitmap, action)
                    cleanupAndStop()
                }
            }
        }, captureHandler)

        // Safety timeout so service never hangs if protected app delivers no frame
        mainHandler.postDelayed({
            if (!isStopping && !frameCaptured) {
                Toast.makeText(this, R.string.msg_secure_window, Toast.LENGTH_SHORT).show()
                cleanupAndStop()
            }
        }, 4200L)

        return START_NOT_STICKY
    }

    private fun startScrollingWithProjection(
        projection: MediaProjection,
        reader: ImageReader,
        width: Int,
        height: Int,
        densityDpi: Int,
    ) {
        val accessibility = ScreenshotAccessibilityService.instance
        if (accessibility == null) {
            Toast.makeText(this, R.string.scrolling_needs_accessibility, Toast.LENGTH_LONG).show()
            cleanupAndStop()
            return
        }

        val app = ScreenshotsApp.instance
        val overlay = app.scrollingOverlayManager
        CaptureStore.resetScrollingFlags()

        overlay.show(
            onFinish = { CaptureStore.finishScrollingRequested = true },
            onCancel = { CaptureStore.cancelScrollingRequested = true },
        )

        serviceScope.launch {
            var stitchedBitmap: Bitmap? = null
            var lastFrame: Bitmap? = null
            var prevContentBottomY = 0
            var sections = 0
            var endedReasonToast: Int? = null
            val settings = app.settingsRepository.getCurrentSettings()

            try {
                delay(320L)
                virtualDisplay = projection.createVirtualDisplay(
                    "ScrollingCaptureDisplay",
                    width,
                    height,
                    densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface,
                    null,
                    captureHandler,
                )
                delay(240L)

                val barInsets = SystemBarsHelper.getSystemBarHeights(this@ScreenCaptureService)
                val density = resources.displayMetrics.density
                val topIgnorePx = (barInsets.topPx + (8f * density).toInt()).coerceAtLeast((24f * density).toInt())
                val bottomIgnorePx = (barInsets.bottomPx + (12f * density).toInt()).coerceAtLeast((36f * density).toInt())

                overlay.setTemporarilyVisible(false)
                delay(70L)
                val first = grabLatestFrame(reader)
                overlay.setTemporarilyVisible(true)

                if (first == null) {
                    endedReasonToast = R.string.msg_secure_window
                    return@launch
                }

                stitchedBitmap = first
                lastFrame = first
                prevContentBottomY = first.height
                sections = 1
                CaptureStore.updateScrollingStatus(ScrollingStatus.Capturing(sections, stitchedBitmap.height))
                overlay.updateProgress(sections, stitchedBitmap.height)

                while (
                    !isStopping &&
                    !CaptureStore.cancelScrollingRequested &&
                    !CaptureStore.finishScrollingRequested &&
                    sections < BitmapStitcher.MAX_SECTIONS &&
                    (stitchedBitmap?.height ?: 0) < BitmapStitcher.MAX_STITCHED_HEIGHT_PX
                ) {
                    overlay.setTemporarilyVisible(false)
                    delay(40L)

                    val scrolled = accessibility.dispatchScrollUpGesture(width, height)
                    if (!scrolled) {
                        overlay.setTemporarilyVisible(true)
                        endedReasonToast = R.string.scrolling_unsupported
                        break
                    }

                    delay(460L)
                    if (isStopping || CaptureStore.cancelScrollingRequested || CaptureStore.finishScrollingRequested) {
                        overlay.setTemporarilyVisible(true)
                        break
                    }

                    val next = grabLatestFrame(reader)
                    overlay.setTemporarilyVisible(true)
                    if (next == null) {
                        endedReasonToast = R.string.msg_secure_window
                        break
                    }

                    val prevFrame = lastFrame!!
                    val isEqual = withContext(Dispatchers.Default) {
                        BitmapStitcher.framesAreEffectivelyEqual(prevFrame, next, topIgnorePx, bottomIgnorePx)
                    }
                    if (isEqual) {
                        next.recycle()
                        endedReasonToast = R.string.scrolling_unsupported
                        break
                    }

                    val overlap = withContext(Dispatchers.Default) {
                        BitmapStitcher.findNewContentOffset(prevFrame, next, topIgnorePx, bottomIgnorePx)
                    }
                    if (overlap == null) {
                        next.recycle()
                        endedReasonToast = R.string.scrolling_unsupported
                        break
                    }

                    val currentBase = stitchedBitmap!!
                    val merged = withContext(Dispatchers.Default) {
                        BitmapStitcher.stitch(currentBase, prevContentBottomY, next, overlap)
                    }
                    if (merged == null) {
                        next.recycle()
                        break
                    }

                    if (merged !== currentBase && currentBase !== prevFrame && !currentBase.isRecycled) {
                        currentBase.recycle()
                    }
                    if (prevFrame !== merged && !prevFrame.isRecycled) {
                        prevFrame.recycle()
                    }
                    stitchedBitmap = merged
                    lastFrame = next
                    prevContentBottomY = overlap.nextContentBottomY
                    sections++

                    CaptureStore.updateScrollingStatus(ScrollingStatus.Capturing(sections, merged.height))
                    overlay.updateProgress(sections, merged.height)
                }

                if (CaptureStore.cancelScrollingRequested) {
                    Toast.makeText(this@ScreenCaptureService, R.string.msg_capture_cancelled, Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val finalBase = stitchedBitmap ?: return@launch
                overlay.setSaving()
                CaptureStore.updateScrollingStatus(ScrollingStatus.Saving)

                val finalBitmap = if (sections > 1 && lastFrame != null) {
                    withContext(Dispatchers.Default) {
                        BitmapStitcher.appendFinalFooter(finalBase, lastFrame!!, barInsets.bottomPx)
                    }
                } else {
                    finalBase
                }

                val ownedFinalBitmap = finalBitmap
                if (finalBitmap === stitchedBitmap) stitchedBitmap = null
                if (finalBitmap === lastFrame) lastFrame = null

                app.feedbackHelper.playShutterSound(settings.screenshotSoundEnabled)
                app.feedbackHelper.vibrateCapture(settings.hapticFeedbackEnabled)

                if (settings.floatingPreviewEnabled) {
                    val thumbnail = withContext(Dispatchers.Default) {
                        MediaStoreHelper.createPreviewThumbnail(ownedFinalBitmap)
                    }
                    val saveJob = app.applicationScope.async(Dispatchers.IO) {
                        try {
                            MediaStoreHelper.saveScreenshotPng(app, ownedFinalBitmap)
                        } finally {
                            if (!ownedFinalBitmap.isRecycled) ownedFinalBitmap.recycle()
                        }
                    }
                    app.floatingPreviewManager.showWithBackgroundSave(
                        thumbnail = thumbnail,
                        saveJob = saveJob,
                        durationMs = settings.previewDuration.millis,
                        hapticEnabled = settings.hapticFeedbackEnabled,
                    )
                    if (sections <= 1 && endedReasonToast != null) {
                        Toast.makeText(this@ScreenCaptureService, endedReasonToast, Toast.LENGTH_LONG).show()
                    }
                } else {
                    val saved = MediaStoreHelper.saveScreenshotPng(this@ScreenCaptureService, ownedFinalBitmap)
                    if (!ownedFinalBitmap.isRecycled) ownedFinalBitmap.recycle()
                    if (saved != null) {
                        Toast.makeText(this@ScreenCaptureService, R.string.msg_saved, Toast.LENGTH_SHORT).show()
                        if (sections <= 1 && endedReasonToast != null) {
                            Toast.makeText(this@ScreenCaptureService, endedReasonToast, Toast.LENGTH_LONG).show()
                        }
                    } else {
                        Toast.makeText(this@ScreenCaptureService, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: Exception) {
                Toast.makeText(this@ScreenCaptureService, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
            } finally {
                val base = stitchedBitmap
                val last = lastFrame
                if (base != null && !base.isRecycled) base.recycle()
                if (last != null && last !== base && !last.isRecycled) last.recycle()
                overlay.hide()
                CaptureStore.updateScrollingStatus(ScrollingStatus.Idle)
                CaptureStore.resetScrollingFlags()
                cleanupAndStop()
            }
        }
    }

    private suspend fun grabLatestFrame(reader: ImageReader): Bitmap? = withContext(Dispatchers.IO) {
        var attempts = 0
        while (attempts < 10 && !isStopping) {
            val img = try {
                reader.acquireLatestImage()
            } catch (_: Exception) {
                null
            }
            if (img != null) {
                return@withContext imageToBitmap(img)
            }
            delay(80L)
            attempts++
        }
        null
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val paddedWidth = image.width + rowPadding / pixelStride
            val raw = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
            raw.copyPixelsFromBuffer(buffer)
            if (paddedWidth != image.width) {
                val cropped = Bitmap.createBitmap(raw, 0, 0, image.width, image.height)
                raw.recycle()
                cropped
            } else {
                raw
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { image.close() }
        }
    }

    private suspend fun handleSingleCapturedBitmap(bitmap: Bitmap?, action: ScreenshotAction) {
        if (bitmap == null) {
            Toast.makeText(this, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
            return
        }

        if (action == ScreenshotAction.PARTIAL) {
            CaptureStore.setPendingPartialBitmap(bitmap)
            val intent = Intent(this, PartialCaptureActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            startActivity(intent)
            return
        }

        val app = ScreenshotsApp.instance
        val settings = app.settingsRepository.getCurrentSettings()
        app.floatingPreviewManager.showCaptureFlash()
        app.feedbackHelper.playShutterSound(settings.screenshotSoundEnabled)
        app.feedbackHelper.vibrateCapture(settings.hapticFeedbackEnabled)

        if (settings.floatingPreviewEnabled) {
            val thumbnail = withContext(Dispatchers.Default) {
                MediaStoreHelper.createPreviewThumbnail(bitmap)
            }
            val saveJob = app.applicationScope.async(Dispatchers.IO) {
                try {
                    MediaStoreHelper.saveScreenshotPng(app, bitmap)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }
            app.floatingPreviewManager.showWithBackgroundSave(
                thumbnail = thumbnail,
                saveJob = saveJob,
                durationMs = settings.previewDuration.millis,
                hapticEnabled = settings.hapticFeedbackEnabled,
            )
        } else {
            val saved = MediaStoreHelper.saveScreenshotPng(this, bitmap)
            if (!bitmap.isRecycled) bitmap.recycle()
            val res = if (saved != null) R.string.msg_saved else R.string.msg_capture_failed
            Toast.makeText(this, res, Toast.LENGTH_SHORT).show()
        }
    }

    private fun startForegroundSafe(): Boolean {
        val notification: Notification = NotificationCompat.Builder(this, ScreenshotsApp.CHANNEL_CAPTURE)
            .setSmallIcon(R.drawable.ic_qs_screenshot)
            .setContentTitle(getString(R.string.notif_capturing_title))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .build()

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun getRealDisplayMetrics(): Triple<Int, Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            val dpi = resources.configuration.densityDpi
            Triple(bounds.width().coerceAtLeast(1), bounds.height().coerceAtLeast(1), dpi)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels.coerceAtLeast(1), metrics.heightPixels.coerceAtLeast(1), metrics.densityDpi)
        }
    }

    private fun cleanupAndStop() {
        if (isStopping) return
        isStopping = true
        mainHandler.removeCallbacksAndMessages(null)
        imageReader?.setOnImageAvailableListener(null, null)
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        stopSelf()
    }

    override fun onDestroy() {
        isStopping = true
        mainHandler.removeCallbacksAndMessages(null)
        serviceScope.cancel()
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { mediaProjection?.stop() }
        captureThread?.quitSafely()
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 4102
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_ACTION_KEY = "extra_action_key"
    }
}
