package com.example.capture

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.example.R
import com.example.data.ScreenshotAction
import com.example.service.ScreenshotAccessibilityService

/**
 * Single clean entry point for executing Full-Screen, Partial, or Scrolling screenshots
 * from MainActivity, Quick Settings Tile, or 3-finger gestures.
 */
object CaptureDispatcher {

    const val EXTRA_ACTION_KEY = "extra_screenshot_action"

    fun triggerCapture(
        context: Context,
        action: ScreenshotAction,
        delayMs: Long = 180L,
    ) {
        val accessibilityService = ScreenshotAccessibilityService.instance
        when (action) {
            ScreenshotAction.FULL_SCREEN, ScreenshotAction.PARTIAL -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && accessibilityService != null) {
                    accessibilityService.captureSingleScreen(action, delayMs)
                } else {
                    launchCaptureRequest(context, action)
                }
            }

            ScreenshotAction.SCROLLING -> {
                if (accessibilityService == null) {
                    CaptureStore.emitToast(context.getString(R.string.scrolling_needs_accessibility))
                    return
                }
                if (!hasOverlayPermission(context)) {
                    CaptureStore.emitToast(context.getString(R.string.scrolling_needs_overlay))
                    return
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    accessibilityService.startScrollingCapture(delayMs)
                } else {
                    // API 24–29 genuine fallback: MediaProjection + AccessibilityService.dispatchGesture
                    launchCaptureRequest(context, action)
                }
            }
        }
    }

    fun hasOverlayPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    private fun launchCaptureRequest(context: Context, action: ScreenshotAction) {
        val intent = Intent(context, CaptureRequestActivity::class.java).apply {
            putExtra(EXTRA_ACTION_KEY, action.key)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        context.startActivity(intent)
    }
}
