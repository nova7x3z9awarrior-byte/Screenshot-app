package com.example.capture

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.ScreenshotAction
import com.example.service.ScreenCaptureService
import com.example.service.ScreenshotAccessibilityService

/**
 * Translucent trampoline activity that:
 * 1. If launched from Quick Settings Tile and AccessibilityService is enabled (API 30+),
 *    triggers instant capture or scrolling immediately after the shade collapses and exits.
 * 2. Otherwise requests MediaProjection permission and hands the result to ScreenCaptureService.
 *
 * NOTE: android:noHistory is intentionally NOT set in AndroidManifest.xml so the permission
 * dialog result callback is always delivered reliably.
 */
class CaptureRequestActivity : ComponentActivity() {

    private var requestedAction: ScreenshotAction = ScreenshotAction.FULL_SCREEN

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
                putExtra(ScreenCaptureService.EXTRA_ACTION_KEY, requestedAction.key)
            }
            try {
                ContextCompat.startForegroundService(this, serviceIntent)
            } catch (_: Exception) {
                Toast.makeText(this, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(this, R.string.msg_capture_cancelled, Toast.LENGTH_SHORT).show()
        }
        finish()
        overrideNoAnim()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overrideNoAnim()

        requestedAction = ScreenshotAction.fromKey(
            intent?.getStringExtra(CaptureDispatcher.EXTRA_ACTION_KEY)
        )
        val fromTile = intent?.getBooleanExtra(EXTRA_FROM_TILE, false) == true
        val accessibility = ScreenshotAccessibilityService.instance

        if (requestedAction == ScreenshotAction.SCROLLING) {
            if (accessibility == null) {
                Toast.makeText(this, R.string.scrolling_needs_accessibility, Toast.LENGTH_LONG).show()
                finish()
                overrideNoAnim()
                return
            }
            if (!CaptureDispatcher.hasOverlayPermission(this)) {
                Toast.makeText(this, R.string.scrolling_needs_overlay, Toast.LENGTH_LONG).show()
                finish()
                overrideNoAnim()
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                accessibility.startScrollingCapture(initialDelayMs = if (fromTile) 450L else 280L)
                finish()
                overrideNoAnim()
                return
            }
            // API 24–29: proceed to MediaProjection prompt for scrolling capture
        }

        if (fromTile && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && accessibility != null) {
            accessibility.captureSingleScreen(requestedAction, delayMs = 380L)
            finish()
            overrideNoAnim()
            return
        }

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun overrideNoAnim() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val EXTRA_FROM_TILE = "extra_from_tile"
    }
}
