package com.example.data

import android.net.Uri
import androidx.annotation.StringRes
import com.example.R

enum class ScreenshotAction(
    val key: String,
    @StringRes val labelRes: Int,
    @StringRes val shortLabelRes: Int,
) {
    FULL_SCREEN(
        key = "full_screen",
        labelRes = R.string.action_full_screen,
        shortLabelRes = R.string.action_full_screen_short,
    ),
    PARTIAL(
        key = "partial",
        labelRes = R.string.action_partial,
        shortLabelRes = R.string.action_partial_short,
    ),
    SCROLLING(
        key = "scrolling",
        labelRes = R.string.action_scrolling,
        shortLabelRes = R.string.action_scrolling_short,
    );

    companion object {
        fun fromKey(key: String?): ScreenshotAction =
            entries.firstOrNull { it.key == key } ?: FULL_SCREEN
    }
}

enum class PreviewDuration(
    val millis: Long,
    val label: String,
) {
    SECONDS_3(3000L, "3.0s"),
    SECONDS_3_5(3500L, "3.5s"),
    SECONDS_4(4000L, "4.0s");

    companion object {
        fun fromMillis(ms: Long?): PreviewDuration =
            entries.firstOrNull { it.millis == ms } ?: SECONDS_3_5
    }
}

data class AppSettings(
    val defaultAction: ScreenshotAction = ScreenshotAction.FULL_SCREEN,
    val floatingPreviewEnabled: Boolean = true,
    val previewDuration: PreviewDuration = PreviewDuration.SECONDS_3_5,
    val screenshotSoundEnabled: Boolean = true,
    val hapticFeedbackEnabled: Boolean = true,
    val gestureSwipeDownEnabled: Boolean = true,
    val gestureLongPressEnabled: Boolean = true,
    val tutorialSeen: Boolean = false,
)

data class CapturedScreenshot(
    val uri: Uri,
    val legacyPath: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val timestampMs: Long = System.currentTimeMillis(),
)

sealed interface ScrollingStatus {
    data object Idle : ScrollingStatus
    data class Capturing(val sectionsCaptured: Int, val totalHeightPx: Int) : ScrollingStatus
    data object Saving : ScrollingStatus
    data class Error(val message: String) : ScrollingStatus
}
