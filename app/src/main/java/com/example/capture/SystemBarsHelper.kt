package com.example.capture

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.WindowInsets
import android.view.WindowManager

/**
 * Reads real status bar and navigation bar heights from WindowInsets (API 30+)
 * or system dimen resources (API 24–29) instead of hardcoded dp constants.
 */
object SystemBarsHelper {

    data class BarInsets(val topPx: Int, val bottomPx: Int)

    @SuppressLint("InternalInsetResource", "DiscouragedApi")
    fun getSystemBarHeights(context: Context): BarInsets {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return try {
                val insets = wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.statusBars() or
                        WindowInsets.Type.navigationBars() or
                        WindowInsets.Type.displayCutout(),
                )
                BarInsets(
                    topPx = insets.top.coerceAtLeast(0),
                    bottomPx = insets.bottom.coerceAtLeast(0),
                )
            } catch (_: Exception) {
                fallbackResourceInsets(context)
            }
        }
        return fallbackResourceInsets(context)
    }

    @SuppressLint("InternalInsetResource", "DiscouragedApi")
    private fun fallbackResourceInsets(context: Context): BarInsets {
        val res = context.resources
        val density = res.displayMetrics.density
        val statusId = res.getIdentifier("status_bar_height", "dimen", "android")
        val navId = res.getIdentifier("navigation_bar_height", "dimen", "android")
        val top = if (statusId > 0) res.getDimensionPixelSize(statusId) else (28f * density).toInt()
        val bottom = if (navId > 0) res.getDimensionPixelSize(navId) else (48f * density).toInt()
        return BarInsets(topPx = top, bottomPx = bottom)
    }
}
