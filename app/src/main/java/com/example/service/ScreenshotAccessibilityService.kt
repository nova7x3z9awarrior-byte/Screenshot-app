package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.annotation.RequiresApi
import com.example.R
import com.example.ScreenshotsApp
import com.example.capture.BitmapStitcher
import com.example.capture.CaptureDispatcher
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

private sealed interface TakeShotResult {
    data class Success(val bitmap: Bitmap) : TakeShotResult
    data object RateLimited : TakeShotResult
    data object SecureOrFailed : TakeShotResult
}

/**
 * Optional AccessibilityService enabling:
 * - Instant zero-prompt screenshots on Android 11+ (API 30+) via takeScreenshot().
 * - Rate-limit-aware retry handling for ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT.
 * - Genuine automatic scrolling capture using real WindowInsets + pixel-accurate stitching.
 * - Reusable dispatchScrollUpGesture() helper for API 24–29 MediaProjection scrolling capture.
 */
class ScreenshotAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var isScrollingActive = false

    @Volatile
    private var isSingleCaptureActive = false

    @Volatile
    private var lastScreenshotAtMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Zero unnecessary background event processing.
    }

    override fun onInterrupt() {
        CaptureStore.cancelScrollingRequested = true
    }

    override fun onUnbind(intent: Intent?): Boolean {
        CaptureStore.cancelScrollingRequested = true
        _isConnected.value = false
        if (instance === this) {
            instance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        _isConnected.value = false
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun captureSingleScreen(action: ScreenshotAction, delayMs: Long = 140L) {
        if (isSingleCaptureActive || isScrollingActive) return
        isSingleCaptureActive = true

        val app = ScreenshotsApp.instance
        // Ensure any previous floating preview disappears before taking the new frame
        app.floatingPreviewManager.hideForCapture()

        serviceScope.launch {
            try {
                if (delayMs > 0) delay(delayMs)
                val settings = app.settingsRepository.getCurrentSettings()
                val result = takeScreenBitmapWithRetry()
                val bitmap = when (result) {
                    is TakeShotResult.Success -> result.bitmap
                    TakeShotResult.RateLimited -> {
                        Toast.makeText(this@ScreenshotAccessibilityService, R.string.msg_rate_limited, Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    TakeShotResult.SecureOrFailed -> {
                        Toast.makeText(this@ScreenshotAccessibilityService, R.string.msg_secure_window, Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                }

                if (action == ScreenshotAction.PARTIAL) {
                    CaptureStore.setPendingPartialBitmap(bitmap)
                    val intent = Intent(this@ScreenshotAccessibilityService, PartialCaptureActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    }
                    startActivity(intent)
                    return@launch
                }

                // Instant shutter flash + sound + haptic right when frame is captured
                app.floatingPreviewManager.showCaptureFlash()
                app.feedbackHelper.playShutterSound(settings.screenshotSoundEnabled)
                app.feedbackHelper.vibrateCapture(settings.hapticFeedbackEnabled)

                if (settings.floatingPreviewEnabled) {
                    val thumbnail = withContext(Dispatchers.Default) {
                        MediaStoreHelper.createPreviewThumbnail(bitmap)
                    }
                    val saveJob = app.applicationScope.async(Dispatchers.IO) {
                        try {
                            MediaStoreHelper.saveScreenshotPng(this@ScreenshotAccessibilityService, bitmap)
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
                    app.applicationScope.launch(Dispatchers.IO) {
                        val saved = try {
                            MediaStoreHelper.saveScreenshotPng(this@ScreenshotAccessibilityService, bitmap)
                        } finally {
                            if (!bitmap.isRecycled) bitmap.recycle()
                        }
                        withContext(Dispatchers.Main) {
                            val res = if (saved != null) R.string.msg_saved else R.string.msg_capture_failed
                            Toast.makeText(this@ScreenshotAccessibilityService, res, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } finally {
                isSingleCaptureActive = false
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun startScrollingCapture(initialDelayMs: Long = 280L) {
        if (isScrollingActive || isSingleCaptureActive) return
        if (!CaptureDispatcher.hasOverlayPermission(this)) {
            Toast.makeText(this, R.string.scrolling_needs_overlay, Toast.LENGTH_LONG).show()
            return
        }

        isScrollingActive = true
        CaptureStore.resetScrollingFlags()

        val app = ScreenshotsApp.instance
        app.floatingPreviewManager.hideForCapture()
        val overlay = app.scrollingOverlayManager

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
                if (initialDelayMs > 0) delay(initialDelayMs)
                CaptureStore.updateScrollingStatus(ScrollingStatus.Capturing(0, 0))

                // Read real system bar heights from WindowInsets instead of hardcoded dp constants
                val barInsets = SystemBarsHelper.getSystemBarHeights(this@ScreenshotAccessibilityService)
                val density = resources.displayMetrics.density
                val topIgnorePx = (barInsets.topPx + (8f * density).toInt()).coerceAtLeast((24f * density).toInt())
                val bottomIgnorePx = (barInsets.bottomPx + (12f * density).toInt()).coerceAtLeast((36f * density).toInt())

                overlay.setTemporarilyVisible(false)
                delay(70L)
                val firstResult = takeScreenBitmapWithRetry()
                overlay.setTemporarilyVisible(true)

                val first = when (firstResult) {
                    is TakeShotResult.Success -> firstResult.bitmap
                    TakeShotResult.RateLimited -> {
                        endedReasonToast = R.string.msg_rate_limited
                        return@launch
                    }
                    TakeShotResult.SecureOrFailed -> {
                        endedReasonToast = R.string.msg_secure_window
                        return@launch
                    }
                }

                stitchedBitmap = first
                lastFrame = first
                prevContentBottomY = first.height
                sections = 1
                CaptureStore.updateScrollingStatus(ScrollingStatus.Capturing(sections, stitchedBitmap.height))
                overlay.updateProgress(sections, stitchedBitmap.height)

                while (
                    !CaptureStore.cancelScrollingRequested &&
                    !CaptureStore.finishScrollingRequested &&
                    sections < BitmapStitcher.MAX_SECTIONS &&
                    (stitchedBitmap?.height ?: 0) < BitmapStitcher.MAX_STITCHED_HEIGHT_PX
                ) {
                    overlay.setTemporarilyVisible(false)
                    delay(40L)

                    val scrolled = dispatchScrollUpGesture(
                        width = first.width,
                        height = first.height,
                    )
                    if (!scrolled) {
                        overlay.setTemporarilyVisible(true)
                        endedReasonToast = R.string.scrolling_unsupported
                        break
                    }

                    // Settle scrolling physics before next frame (tightened for snappier capture)
                    delay(460L)
                    if (CaptureStore.cancelScrollingRequested || CaptureStore.finishScrollingRequested) {
                        overlay.setTemporarilyVisible(true)
                        break
                    }

                    val nextResult = takeScreenBitmapWithRetry()
                    overlay.setTemporarilyVisible(true)

                    val next = when (nextResult) {
                        is TakeShotResult.Success -> nextResult.bitmap
                        TakeShotResult.RateLimited -> {
                            endedReasonToast = R.string.msg_rate_limited
                            break
                        }
                        TakeShotResult.SecureOrFailed -> {
                            endedReasonToast = R.string.msg_secure_window
                            break
                        }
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
                    Toast.makeText(
                        this@ScreenshotAccessibilityService,
                        R.string.msg_capture_cancelled,
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@launch
                }

                val finalBase = stitchedBitmap ?: run {
                    endedReasonToast?.let {
                        Toast.makeText(this@ScreenshotAccessibilityService, it, Toast.LENGTH_LONG).show()
                    }
                    return@launch
                }
                overlay.setSaving()
                CaptureStore.updateScrollingStatus(ScrollingStatus.Saving)

                val finalBitmap = if (sections > 1 && lastFrame != null) {
                    withContext(Dispatchers.Default) {
                        BitmapStitcher.appendFinalFooter(finalBase, lastFrame!!, barInsets.bottomPx)
                    }
                } else {
                    finalBase
                }

                // Detach ownership when handing off to background save so finally never recycles early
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
                            MediaStoreHelper.saveScreenshotPng(this@ScreenshotAccessibilityService, ownedFinalBitmap)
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
                        Toast.makeText(this@ScreenshotAccessibilityService, endedReasonToast, Toast.LENGTH_LONG).show()
                    }
                } else {
                    val saved = MediaStoreHelper.saveScreenshotPng(this@ScreenshotAccessibilityService, ownedFinalBitmap)
                    if (!ownedFinalBitmap.isRecycled) ownedFinalBitmap.recycle()
                    if (saved != null) {
                        Toast.makeText(this@ScreenshotAccessibilityService, R.string.msg_saved, Toast.LENGTH_SHORT).show()
                        if (sections <= 1 && endedReasonToast != null) {
                            Toast.makeText(this@ScreenshotAccessibilityService, endedReasonToast, Toast.LENGTH_LONG).show()
                        }
                    } else {
                        Toast.makeText(this@ScreenshotAccessibilityService, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            } finally {
                val base = stitchedBitmap
                val last = lastFrame
                if (base != null && !base.isRecycled) base.recycle()
                if (last != null && last !== base && !last.isRecycled) last.recycle()
                overlay.hide()
                CaptureStore.updateScrollingStatus(ScrollingStatus.Idle)
                CaptureStore.resetScrollingFlags()
                isScrollingActive = false
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun takeScreenBitmapWithRetry(): TakeShotResult {
        // Respect Android's ~1s minimum cooldown between AccessibilityService.takeScreenshot() calls
        val elapsed = SystemClock.elapsedRealtime() - lastScreenshotAtMs
        if (lastScreenshotAtMs > 0L && elapsed < MIN_SCREENSHOT_INTERVAL_MS) {
            delay(MIN_SCREENSHOT_INTERVAL_MS - elapsed)
        }
        val firstAttempt = takeScreenBitmapApi30()
        if (firstAttempt is TakeShotResult.RateLimited) {
            delay(650L)
            return takeScreenBitmapApi30()
        }
        return firstAttempt
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun takeScreenBitmapApi30(): TakeShotResult = suspendCancellableCoroutine { cont ->
        try {
            lastScreenshotAtMs = SystemClock.elapsedRealtime()
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val buffer = screenshot.hardwareBuffer
                        val colorSpace = screenshot.colorSpace
                        serviceScope.launch(Dispatchers.Default) {
                            val bitmap = try {
                                val wrapped = Bitmap.wrapHardwareBuffer(buffer, colorSpace)
                                val copy = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                                wrapped?.recycle()
                                copy
                            } catch (_: Exception) {
                                null
                            } finally {
                                buffer.close()
                            }
                            if (cont.isActive) {
                                cont.resume(
                                    if (bitmap != null) TakeShotResult.Success(bitmap)
                                    else TakeShotResult.SecureOrFailed
                                )
                            } else if (bitmap != null && !bitmap.isRecycled) {
                                bitmap.recycle()
                            }
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) {
                            val res = if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                                TakeShotResult.RateLimited
                            } else {
                                TakeShotResult.SecureOrFailed
                            }
                            cont.resume(res)
                        }
                    }
                },
            )
        } catch (_: Exception) {
            if (cont.isActive) cont.resume(TakeShotResult.SecureOrFailed)
        }
    }

    suspend fun dispatchScrollUpGesture(width: Int, height: Int): Boolean =
        suspendCancellableCoroutine { cont ->
            val x = (width * 0.5f).coerceAtLeast(10f)
            val startY = (height * 0.74f).coerceAtLeast(20f)
            val endY = (height * 0.28f).coerceAtLeast(10f)
            val path = Path().apply {
                moveTo(x, startY)
                lineTo(x, endY)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 380L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val dispatched = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null,
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }

    companion object {
        private const val MIN_SCREENSHOT_INTERVAL_MS = 1050L

        @Volatile
        var instance: ScreenshotAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }
}
