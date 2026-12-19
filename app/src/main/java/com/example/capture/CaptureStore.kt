package com.example.capture

import android.graphics.Bitmap
import com.example.data.CapturedScreenshot
import com.example.data.ScrollingStatus
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class InAppPreviewData(
    val id: Long,
    val screenshot: CapturedScreenshot?,
    val saveDeferred: Deferred<CapturedScreenshot?>? = null,
    val thumbnail: Bitmap,
    val durationMs: Long,
    val hapticEnabled: Boolean,
)

/**
 * Lightweight single-slot handoff for temporary capture bitmaps and scrolling status.
 * Avoids writing uncropped temp screenshots to the user's Gallery.
 */
object CaptureStore {

    private val lock = Any()
    private var pendingPartialBitmap: Bitmap? = null

    private val _scrollingStatus = MutableStateFlow<ScrollingStatus>(ScrollingStatus.Idle)
    val scrollingStatus: StateFlow<ScrollingStatus> = _scrollingStatus.asStateFlow()

    private val _inAppPreview = MutableStateFlow<InAppPreviewData?>(null)
    val inAppPreview: StateFlow<InAppPreviewData?> = _inAppPreview.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    @Volatile
    var cancelScrollingRequested: Boolean = false

    @Volatile
    var finishScrollingRequested: Boolean = false

    fun setPendingPartialBitmap(bitmap: Bitmap) {
        synchronized(lock) {
            val previous = pendingPartialBitmap
            pendingPartialBitmap = bitmap
            if (previous != null && previous !== bitmap && !previous.isRecycled) {
                previous.recycle()
            }
        }
    }

    fun getPendingPartialBitmap(): Bitmap? {
        synchronized(lock) {
            return pendingPartialBitmap?.takeIf { !it.isRecycled }
        }
    }

    /**
     * Transfers ownership of the pending bitmap without recycling it yet so background cropping
     * can safely finish after the Activity closes.
     */
    fun takePendingPartialBitmap(): Bitmap? {
        synchronized(lock) {
            val bmp = pendingPartialBitmap?.takeIf { !it.isRecycled }
            pendingPartialBitmap = null
            return bmp
        }
    }

    fun consumeAndRecyclePendingPartialBitmap() {
        synchronized(lock) {
            pendingPartialBitmap?.let {
                if (!it.isRecycled) {
                    it.recycle()
                }
            }
            pendingPartialBitmap = null
        }
    }

    fun updateScrollingStatus(status: ScrollingStatus) {
        _scrollingStatus.value = status
    }

    fun resetScrollingFlags() {
        cancelScrollingRequested = false
        finishScrollingRequested = false
    }

    fun postInAppPreview(data: InAppPreviewData) {
        val old = _inAppPreview.value
        _inAppPreview.value = data
        if (old != null && old.thumbnail !== data.thumbnail && !old.thumbnail.isRecycled) {
            old.thumbnail.recycle()
        }
    }

    fun clearInAppPreview() {
        val old = _inAppPreview.value
        _inAppPreview.value = null
        if (old != null && !old.thumbnail.isRecycled) {
            old.thumbnail.recycle()
        }
    }

    fun emitToast(message: String) {
        _toastMessage.value = message
    }

    fun clearToast() {
        _toastMessage.value = null
    }
}
