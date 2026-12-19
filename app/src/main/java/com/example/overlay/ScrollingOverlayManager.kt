package com.example.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.example.R

/**
 * Compact solid-color floating progress bar shown during Scrolling Screenshot capture.
 * Uses localized string resources, reads density dynamically, and hides briefly during frame snaps.
 */
class ScrollingOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootView: LinearLayout? = null
    private var statusTextView: TextView? = null
    private var finishButtonView: TextView? = null

    fun show(
        onFinish: () -> Unit,
        onCancel: () -> Unit,
    ) {
        mainHandler.post {
            if (!canDrawOverlays()) return@post
            hideInternal()

            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val root = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(24).toFloat()
                    setColor(Color.parseColor("#202020"))
                    setStroke(dp(1), Color.parseColor("#383838"))
                }
                setPadding(dp(14), dp(8), dp(10), dp(8))
            }

            val spinner = ProgressBar(context).apply {
                isIndeterminate = true
                indeterminateDrawable?.setTint(Color.parseColor("#2878F0"))
            }
            root.addView(spinner, LinearLayout.LayoutParams(dp(20), dp(20)))

            val statusTv = TextView(context).apply {
                text = context.getString(R.string.scrolling_capturing)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(10), 0, dp(12), 0)
            }
            root.addView(
                statusTv,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )

            val cancelBtn = TextView(context).apply {
                text = context.getString(R.string.scrolling_cancel)
                setTextColor(Color.parseColor("#CFCFCF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.CENTER
                minHeight = dp(40)
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.parseColor("#2E2E2E"))
                }
                setOnClickListener { onCancel() }
            }
            root.addView(
                cancelBtn,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { rightMargin = dp(8) },
            )

            val finishBtn = TextView(context).apply {
                text = context.getString(R.string.scrolling_finish)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.CENTER
                minHeight = dp(40)
                setPadding(dp(14), dp(6), dp(14), dp(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.parseColor("#2878F0"))
                }
                setOnClickListener { onFinish() }
            }
            root.addView(
                finishBtn,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = dp(42)
            }

            try {
                windowManager.addView(root, params)
                rootView = root
                statusTextView = statusTv
                finishButtonView = finishBtn
            } catch (_: Exception) {
                rootView = null
            }
        }
    }

    fun updateProgress(sections: Int, heightPx: Int) {
        mainHandler.post {
            statusTextView?.text = context.getString(R.string.scrolling_progress, sections, heightPx)
        }
    }

    fun setSaving() {
        mainHandler.post {
            statusTextView?.text = context.getString(R.string.scrolling_saving)
            finishButtonView?.isEnabled = false
            finishButtonView?.alpha = 0.5f
        }
    }

    fun setTemporarilyVisible(visible: Boolean) {
        mainHandler.post {
            rootView?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        }
    }

    fun hide() {
        mainHandler.post { hideInternal() }
    }

    private fun hideInternal() {
        rootView?.let { view ->
            view.animate().cancel()
            runCatching {
                if (view.isAttachedToWindow) {
                    windowManager.removeViewImmediate(view)
                }
            }
        }
        rootView = null
        statusTextView = null
        finishButtonView = null
    }

    private fun canDrawOverlays(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
