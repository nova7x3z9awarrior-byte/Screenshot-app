package com.example.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.example.R
import com.example.capture.CaptureStore
import com.example.capture.FeedbackHelper
import com.example.capture.InAppPreviewData
import com.example.capture.MediaStoreHelper
import com.example.data.CapturedScreenshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.hypot

/**
 * Displays a compact, rounded, solid-color floating screenshot preview pinned to the
 * physical LEFT side of the screen:
 * - Reads display density & bounds dynamically (never stale after display zoom/rotation).
 * - Clamps dragged preview coordinates inside visible screen bounds.
 * - Cancels running ViewPropertyAnimators cleanly on dismiss.
 * - Auto-dismisses after 3–4s, taps open default Gallery, dragging to bottom deletes from MediaStore.
 */
class FloatingPreviewManager(
    private val context: Context,
    private val feedbackHelper: FeedbackHelper,
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var previewContainer: FrameLayout? = null
    private var previewParams: WindowManager.LayoutParams? = null
    private var deleteTargetView: LinearLayout? = null
    private var deleteTargetParams: WindowManager.LayoutParams? = null
    private var flashView: View? = null

    private var currentScreenshot: CapturedScreenshot? = null
    private var currentSaveJob: Deferred<CapturedScreenshot?>? = null
    private var currentPreviewId: Long = 0L
    private var currentThumbnail: Bitmap? = null
    private var currentDurationMs: Long = 3500L
    private var hapticEnabled: Boolean = true
    private var isOverDeleteTarget: Boolean = false
    private var isDragging: Boolean = false
    private var isDismissing: Boolean = false
    private var snapAnimator: ValueAnimator? = null

    private val idCounter = AtomicLong(1L)

    private fun baseMarginStartPx(): Int = dp(14)
    private fun baseOffsetYPx(): Int = dp(96)

    private val autoDismissRunnable = Runnable {
        if (!isDragging) {
            animateDismissLeft()
        }
    }

    /**
     * Dismisses any visible floating preview immediately so it never appears inside a new screenshot.
     */
    fun hideForCapture() {
        mainHandler.post {
            CaptureStore.clearInAppPreview()
            dismissImmediate()
        }
    }

    /**
     * Shows a crisp, brief white screen flash to give immediate native shutter feedback.
     */
    fun showCaptureFlash() {
        if (!canDrawOverlays()) return
        mainHandler.post {
            flashView?.let {
                it.animate().cancel()
                safeRemoveView(it)
                flashView = null
            }
            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val view = View(context).apply {
                setBackgroundColor(Color.WHITE)
                alpha = 0.52f
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            )
            try {
                windowManager.addView(view, params)
                flashView = view
                view.animate()
                    .alpha(0f)
                    .setDuration(150L)
                    .setInterpolator(DecelerateInterpolator())
                    .setListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            safeRemoveView(view)
                            if (flashView === view) flashView = null
                        }
                    })
                    .start()
            } catch (_: Exception) {
                flashView = null
            }
        }
    }

    fun show(
        screenshot: CapturedScreenshot,
        fullBitmap: Bitmap,
        durationMs: Long,
        hapticEnabled: Boolean,
    ) {
        val id = idCounter.incrementAndGet()
        val thumbnail = MediaStoreHelper.createPreviewThumbnail(fullBitmap)
        mainHandler.post {
            showThumbnailInternal(
                id = id,
                screenshot = screenshot,
                saveJob = null,
                thumbnail = thumbnail,
                durationMs = durationMs,
                hapticEnabled = hapticEnabled,
            )
        }
    }

    /**
     * Immediately displays the left-side preview thumbnail while lossless PNG saving continues
     * in the background. Tapping or deleting awaits completion transparently if still saving.
     */
    fun showWithBackgroundSave(
        thumbnail: Bitmap,
        saveJob: Deferred<CapturedScreenshot?>,
        durationMs: Long,
        hapticEnabled: Boolean,
    ) {
        val id = idCounter.incrementAndGet()
        mainHandler.post {
            showThumbnailInternal(
                id = id,
                screenshot = null,
                saveJob = saveJob,
                thumbnail = thumbnail,
                durationMs = durationMs,
                hapticEnabled = hapticEnabled,
            )
        }
        scope.launch {
            val saved = saveJob.await()
            if (saved == null) {
                Toast.makeText(context, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
                if (currentPreviewId == id) {
                    dismissImmediate()
                }
            } else if (currentSaveJob === saveJob) {
                currentScreenshot = saved
            }
        }
    }

    private fun showThumbnailInternal(
        id: Long,
        screenshot: CapturedScreenshot?,
        saveJob: Deferred<CapturedScreenshot?>?,
        thumbnail: Bitmap,
        durationMs: Long,
        hapticEnabled: Boolean,
    ) {
        if (canDrawOverlays()) {
            CaptureStore.clearInAppPreview()
            showOverlayPreview(id, screenshot, saveJob, thumbnail, durationMs, hapticEnabled)
        } else {
            CaptureStore.postInAppPreview(
                InAppPreviewData(
                    id = id,
                    screenshot = screenshot,
                    saveDeferred = saveJob,
                    thumbnail = thumbnail,
                    durationMs = durationMs,
                    hapticEnabled = hapticEnabled,
                )
            )
        }
    }

    fun canDrawOverlays(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    private fun showOverlayPreview(
        id: Long,
        screenshot: CapturedScreenshot?,
        saveJob: Deferred<CapturedScreenshot?>?,
        thumbnail: Bitmap,
        durationMs: Long,
        hapticEnabled: Boolean,
    ) {
        dismissImmediate()

        this.currentPreviewId = id
        this.currentScreenshot = screenshot
        this.currentSaveJob = saveJob
        this.currentThumbnail = thumbnail
        this.currentDurationMs = durationMs
        this.hapticEnabled = hapticEnabled
        this.isDismissing = false
        this.isDragging = false
        this.isOverDeleteTarget = false

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val maxPreviewW = dp(104)
        val maxPreviewH = dp(176)
        val aspect = thumbnail.width.toFloat() / thumbnail.height.coerceAtLeast(1).toFloat()
        val imgW: Int
        val imgH: Int
        if (aspect >= maxPreviewW.toFloat() / maxPreviewH.toFloat()) {
            imgW = maxPreviewW
            imgH = (maxPreviewW / aspect).toInt().coerceIn(dp(64), maxPreviewH)
        } else {
            imgH = maxPreviewH
            imgW = (maxPreviewH * aspect).toInt().coerceIn(dp(56), maxPreviewW)
        }

        val framePad = dp(4)
        val totalW = imgW + framePad * 2
        val totalH = imgH + framePad * 2

        val container = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#202020"))
                setStroke(dp(1), Color.parseColor("#3A3A3A"))
            }
            setPadding(framePad, framePad, framePad, framePad)
            contentDescription = context.getString(R.string.cd_preview_thumbnail)
            clipToOutline = true
        }

        val imageView = ImageView(context).apply {
            setImageBitmap(thumbnail)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.BLACK)
            }
            clipToOutline = true
        }
        container.addView(
            imageView,
            FrameLayout.LayoutParams(imgW, imgH, Gravity.CENTER),
        )

        val params = WindowManager.LayoutParams(
            totalW,
            totalH,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.LEFT or Gravity.BOTTOM
            x = baseMarginStartPx()
            y = baseOffsetYPx()
        }

        attachTouchListener(container, params, totalW, totalH)

        container.translationX = -(totalW + baseMarginStartPx()).toFloat()
        container.alpha = 0f

        try {
            windowManager.addView(container, params)
            previewContainer = container
            previewParams = params
            container.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(220L)
                .setInterpolator(DecelerateInterpolator())
                .start()
            scheduleAutoDismiss()
        } catch (_: Exception) {
            cleanupPreviewViews()
            CaptureStore.postInAppPreview(
                InAppPreviewData(
                    id = id,
                    screenshot = screenshot,
                    saveDeferred = saveJob,
                    thumbnail = thumbnail,
                    durationMs = durationMs,
                    hapticEnabled = hapticEnabled,
                )
            )
            currentThumbnail = null
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTouchListener(
        view: View,
        params: WindowManager.LayoutParams,
        totalW: Int,
        totalH: Int,
    ) {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startParamX = 0
        var startParamY = 0
        var movedBeyondSlop = false

        view.setOnTouchListener { _, event ->
            if (isDismissing) return@setOnTouchListener false

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    mainHandler.removeCallbacks(autoDismissRunnable)
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startParamX = params.x
                    startParamY = params.y
                    movedBeyondSlop = false
                    isDragging = false
                    isOverDeleteTarget = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!movedBeyondSlop && hypot(dx, dy) > touchSlop) {
                        movedBeyondSlop = true
                        isDragging = true
                        showDeleteTarget()
                        view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(110L).start()
                    }
                    if (isDragging) {
                        val (screenW, screenH) = getScreenSizePx()
                        val minX = dp(4)
                        val maxX = (screenW - totalW - dp(4)).coerceAtLeast(minX)
                        val minY = dp(8)
                        val maxY = (screenH - totalH - dp(24)).coerceAtLeast(minY)
                        params.x = (startParamX + dx.toInt()).coerceIn(minX, maxX)
                        params.y = (startParamY - dy.toInt()).coerceIn(minY, maxY)
                        safeUpdateLayout(view, params)
                        updateDeleteTargetHover(event.rawX, event.rawY, view)
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!movedBeyondSlop) {
                        val shot = currentScreenshot
                        val saveJob = currentSaveJob
                        dismissImmediate()
                        if (shot != null) {
                            MediaStoreHelper.openInDefaultGallery(context, shot)
                        } else if (saveJob != null) {
                            scope.launch {
                                val resolved = saveJob.await()
                                if (resolved != null) {
                                    MediaStoreHelper.openInDefaultGallery(context, resolved)
                                } else {
                                    Toast.makeText(context, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    } else if (isOverDeleteTarget) {
                        performDeleteAndDismiss()
                    } else {
                        hideDeleteTarget()
                        isDragging = false
                        view.animate().scaleX(1f).scaleY(1f).setDuration(160L).start()
                        snapBackToLeftEdge(view, params)
                        scheduleAutoDismiss()
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    hideDeleteTarget()
                    isDragging = false
                    view.animate().scaleX(1f).scaleY(1f).setDuration(160L).start()
                    snapBackToLeftEdge(view, params)
                    scheduleAutoDismiss()
                    true
                }

                else -> false
            }
        }
    }

    private fun showDeleteTarget() {
        if (deleteTargetView != null) return
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val target = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = createDeleteTargetBackground(highlighted = false)
            setPadding(dp(24), dp(12), dp(24), dp(12))
        }

        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_delete_target)
            setColorFilter(Color.WHITE)
            contentDescription = context.getString(R.string.cd_delete_icon)
        }
        val label = TextView(context).apply {
            text = context.getString(R.string.delete_target_label)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }

        target.addView(icon, LinearLayout.LayoutParams(dp(24), dp(24)))
        target.addView(
            label,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) },
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }

        target.translationY = dp(80).toFloat()
        target.alpha = 0f

        try {
            windowManager.addView(target, params)
            deleteTargetView = target
            deleteTargetParams = params
            target.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } catch (_: Exception) {
            deleteTargetView = null
        }
    }

    private fun updateDeleteTargetHover(rawX: Float, rawY: Float, previewView: View) {
        val target = deleteTargetView ?: return
        val location = IntArray(2)
        target.getLocationOnScreen(location)
        val hitPad = dp(38)
        val left = location[0] - hitPad
        val right = location[0] + target.width + hitPad
        val top = location[1] - hitPad
        val bottom = location[1] + target.height + hitPad

        val nowInside = rawX >= left && rawX <= right && rawY >= top && rawY <= bottom
        if (nowInside != isOverDeleteTarget) {
            isOverDeleteTarget = nowInside
            val bg = target.background as? GradientDrawable
            if (bg != null) {
                if (nowInside) {
                    bg.setColor(Color.parseColor("#E53935"))
                    bg.setStroke(dp(1), Color.parseColor("#FF8A80"))
                } else {
                    bg.setColor(Color.parseColor("#202020"))
                    bg.setStroke(dp(1), Color.parseColor("#444444"))
                }
            } else {
                target.background = createDeleteTargetBackground(highlighted = nowInside)
            }
            val targetScale = if (nowInside) 1.15f else 1f
            target.animate()
                .scaleX(targetScale)
                .scaleY(targetScale)
                .setDuration(140L)
                .setInterpolator(OvershootInterpolator(1.6f))
                .start()
            val previewScale = if (nowInside) 0.72f else 0.92f
            previewView.animate()
                .scaleX(previewScale)
                .scaleY(previewScale)
                .alpha(if (nowInside) 0.8f else 1f)
                .setDuration(120L)
                .start()
            if (nowInside) {
                feedbackHelper.vibrateTick(hapticEnabled)
            }
        }
    }

    private fun createDeleteTargetBackground(highlighted: Boolean): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(28).toFloat()
            if (highlighted) {
                setColor(Color.parseColor("#E53935"))
                setStroke(dp(1), Color.parseColor("#FF8A80"))
            } else {
                setColor(Color.parseColor("#202020"))
                setStroke(dp(1), Color.parseColor("#444444"))
            }
        }

    private fun hideDeleteTarget() {
        val target = deleteTargetView ?: return
        deleteTargetView = null
        deleteTargetParams = null
        target.animate().cancel()
        target.animate()
            .translationY(dp(60).toFloat())
            .alpha(0f)
            .setDuration(140L)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    safeRemoveView(target)
                }
            })
            .start()
    }

    private fun snapBackToLeftEdge(view: View, params: WindowManager.LayoutParams) {
        val startX = params.x
        val startY = params.y
        val targetX = baseMarginStartPx()
        val targetY = baseOffsetYPx()
        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 200L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                params.x = (startX + (targetX - startX) * f).toInt()
                params.y = (startY + (targetY - startY) * f).toInt()
                safeUpdateLayout(view, params)
            }
            start()
        }
    }

    private fun performDeleteAndDismiss() {
        isDismissing = true
        val shot = currentScreenshot
        val saveJob = currentSaveJob
        val view = previewContainer
        feedbackHelper.vibrateDelete(hapticEnabled)

        if (view != null) {
            view.animate().cancel()
            view.animate()
                .scaleX(0.3f)
                .scaleY(0.3f)
                .alpha(0f)
                .setDuration(160L)
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        dismissImmediate()
                    }
                })
                .start()
        } else {
            dismissImmediate()
        }

        if (shot != null || saveJob != null) {
            scope.launch {
                val resolved = shot ?: saveJob?.await()
                val ok = resolved != null && MediaStoreHelper.deleteScreenshot(context, resolved)
                withContext(Dispatchers.Main) {
                    val res = if (ok) R.string.msg_deleted else R.string.msg_delete_failed
                    Toast.makeText(context, res, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun animateDismissLeft() {
        if (isDismissing) return
        val view = previewContainer ?: return
        isDismissing = true
        val slideOut = -(view.width + baseMarginStartPx() + dp(24)).toFloat()
        view.animate().cancel()
        view.animate()
            .translationX(slideOut)
            .alpha(0f)
            .setDuration(200L)
            .setInterpolator(DecelerateInterpolator())
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    dismissImmediate()
                }
            })
            .start()
    }

    private fun scheduleAutoDismiss() {
        mainHandler.removeCallbacks(autoDismissRunnable)
        mainHandler.postDelayed(autoDismissRunnable, currentDurationMs)
    }

    fun dismissImmediate() {
        mainHandler.removeCallbacks(autoDismissRunnable)
        snapAnimator?.cancel()
        snapAnimator = null
        previewContainer?.animate()?.cancel()
        deleteTargetView?.animate()?.cancel()
        cleanupPreviewViews()
        deleteTargetView?.let { safeRemoveView(it) }
        deleteTargetView = null
        deleteTargetParams = null
        isDragging = false
        isOverDeleteTarget = false
        isDismissing = false
        currentScreenshot = null
        currentSaveJob = null
        currentThumbnail?.let { if (!it.isRecycled) it.recycle() }
        currentThumbnail = null
    }

    private fun cleanupPreviewViews() {
        previewContainer?.let { safeRemoveView(it) }
        previewContainer = null
        previewParams = null
    }

    private fun safeUpdateLayout(view: View, params: WindowManager.LayoutParams) {
        if (view.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    private fun safeRemoveView(view: View) {
        runCatching {
            if (view.isAttachedToWindow) {
                windowManager.removeViewImmediate(view)
            }
        }
    }

    private fun getScreenSizePx(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            Pair(bounds.width().coerceAtLeast(1), bounds.height().coerceAtLeast(1))
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            Pair(metrics.widthPixels.coerceAtLeast(1), metrics.heightPixels.coerceAtLeast(1))
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
