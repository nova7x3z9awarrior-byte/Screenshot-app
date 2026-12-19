package com.example.capture

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import kotlin.math.abs

/**
 * Lightweight, accidental-trigger-resistant 3-finger gesture detector.
 *
 * - Swipe down with 3 fingers -> full-screen screenshot
 * - Long press with 3 fingers -> partial screenshot selection
 */
class ThreeFingerGestureDetector(
    context: Context,
    private val isSwipeDownEnabled: () -> Boolean,
    private val isLongPressEnabled: () -> Boolean,
    private val onSwipeDown: () -> Unit,
    private val onLongPress: () -> Unit,
) {
    private val density = context.resources.displayMetrics.density
    private val swipeDistanceThresholdPx = 76f * density
    private val maxLongPressDriftPx = 22f * density
    private val maxSwipeDurationMs = 950L
    private val longPressDurationMs = 520L
    private val cooldownMs = 1100L

    private val handler = Handler(Looper.getMainLooper())
    private var tracking = false
    private var triggered = false
    private var startTimeMs = 0L
    private var lastTriggerTimeMs = 0L
    private var startAvgX = 0f
    private var startAvgY = 0f

    private val longPressRunnable = Runnable {
        if (tracking && !triggered && isLongPressEnabled()) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastTriggerTimeMs >= cooldownMs) {
                triggered = true
                lastTriggerTimeMs = now
                tracking = false
                onLongPress()
            }
        }
    }

    fun onTouchEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount == 3) {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastTriggerTimeMs < cooldownMs) {
                        cancel()
                        return
                    }
                    if (!isSwipeDownEnabled() && !isLongPressEnabled()) {
                        cancel()
                        return
                    }
                    tracking = true
                    triggered = false
                    startTimeMs = now
                    startAvgX = averageX(event)
                    startAvgY = averageY(event)
                    handler.removeCallbacks(longPressRunnable)
                    if (isLongPressEnabled()) {
                        handler.postDelayed(longPressRunnable, longPressDurationMs)
                    }
                } else if (event.pointerCount > 3) {
                    // Reject palm / accidental 4+ finger contact
                    cancel()
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (!tracking || triggered) return
                if (event.pointerCount != 3) {
                    cancel()
                    return
                }
                val avgX = averageX(event)
                val avgY = averageY(event)
                val dx = abs(avgX - startAvgX)
                val dy = avgY - startAvgY

                // Cancel long-press if fingers drift outside stationary radius
                if (dx > maxLongPressDriftPx || abs(dy) > maxLongPressDriftPx) {
                    handler.removeCallbacks(longPressRunnable)
                }

                // Trigger 3-finger swipe down when motion is clearly downward and timely
                val elapsed = SystemClock.elapsedRealtime() - startTimeMs
                if (
                    isSwipeDownEnabled() &&
                    dy >= swipeDistanceThresholdPx &&
                    dy > dx * 1.4f &&
                    elapsed <= maxSwipeDurationMs
                ) {
                    triggered = true
                    lastTriggerTimeMs = SystemClock.elapsedRealtime()
                    handler.removeCallbacks(longPressRunnable)
                    tracking = false
                    onSwipeDown()
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (tracking && event.pointerCount <= 3) {
                    cancel()
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cancel()
            }
        }
    }

    fun cancel() {
        tracking = false
        handler.removeCallbacks(longPressRunnable)
    }

    private fun averageX(event: MotionEvent): Float {
        var sum = 0f
        val count = event.pointerCount.coerceAtMost(3)
        for (i in 0 until count) sum += event.getX(i)
        return sum / count.coerceAtLeast(1)
    }

    private fun averageY(event: MotionEvent): Float {
        var sum = 0f
        val count = event.pointerCount.coerceAtMost(3)
        for (i in 0 until count) sum += event.getY(i)
        return sum / count.coerceAtLeast(1)
    }
}
