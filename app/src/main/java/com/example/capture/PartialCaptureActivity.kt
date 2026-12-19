package com.example.capture

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.example.R
import com.example.ScreenshotsApp
import com.example.ui.PartialActiveSelectionCanvas
import com.example.ui.PartialDemoOverlay
import com.example.ui.SelectionShape
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.ScreenshotsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class DragHandle {
    NONE, MOVE,
    TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT,
    LEFT, RIGHT, TOP, BOTTOM,
    NEW_SHAPE,
}

private val OverlayControlBg = Color(0xCC222222)
private val OverlayControlBorder = Color(0x4DFFFFFF)

class PartialCaptureActivity : ComponentActivity() {

    private var saving = false
    private var ownershipTransferred = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        overrideNoAnim()

        val sourceBitmap = CaptureStore.getPendingPartialBitmap()
        if (sourceBitmap == null) {
            Toast.makeText(this, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // Lock orientation to match the captured frame so selection never misaligns on rotation
        requestedOrientation = if (sourceBitmap.width > sourceBitmap.height) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }

        val app = ScreenshotsApp.instance
        setContent {
            ScreenshotsTheme {
                PartialCaptureScreen(
                    bitmap = sourceBitmap,
                    onTickHaptic = { app.feedbackHelper.vibrateTick(true) },
                    onCancel = {
                        if (!saving) {
                            CaptureStore.consumeAndRecyclePendingPartialBitmap()
                            finish()
                            overrideNoAnim()
                        }
                    },
                    onSaveCrop = { normalizedRect, shape ->
                        if (!saving) {
                            saving = true
                            saveCroppedSelectionInstant(normalizedRect, shape)
                        }
                    },
                )
            }
        }
    }

    /**
     * Crops the selected region (rectangle or transparent anti-aliased oval PNG),
     * closes the selection screen immediately, displays the left-side preview right away,
     * and encodes/saves the lossless PNG asynchronously in the background.
     */
    private fun saveCroppedSelectionInstant(norm: Rect, shape: SelectionShape) {
        val ownedSource = CaptureStore.takePendingPartialBitmap()
        if (ownedSource == null || ownedSource.isRecycled) {
            Toast.makeText(this, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
            finish()
            overrideNoAnim()
            return
        }
        ownershipTransferred = true

        lifecycleScope.launch {
            val app = ScreenshotsApp.instance
            val settings = app.settingsRepository.getCurrentSettings()

            val cropped = withContext(Dispatchers.Default) {
                try {
                    cropSelectionBitmap(ownedSource, norm, shape)
                } finally {
                    if (!ownedSource.isRecycled) ownedSource.recycle()
                }
            }

            if (cropped == null) {
                Toast.makeText(this@PartialCaptureActivity, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
                finish()
                overrideNoAnim()
                return@launch
            }

            // Immediate shutter sound & haptic feedback
            app.feedbackHelper.playShutterSound(settings.screenshotSoundEnabled)
            app.feedbackHelper.vibrateCapture(settings.hapticFeedbackEnabled)

            if (settings.floatingPreviewEnabled) {
                val thumbnail = withContext(Dispatchers.Default) {
                    MediaStoreHelper.createPreviewThumbnail(cropped)
                }
                val saveJob = app.applicationScope.async(Dispatchers.IO) {
                    try {
                        MediaStoreHelper.saveScreenshotPng(app, cropped)
                    } finally {
                        if (!cropped.isRecycled) cropped.recycle()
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
                        MediaStoreHelper.saveScreenshotPng(app, cropped)
                    } finally {
                        if (!cropped.isRecycled) cropped.recycle()
                    }
                    withContext(Dispatchers.Main) {
                        val res = if (saved != null) R.string.msg_saved else R.string.msg_capture_failed
                        Toast.makeText(app, res, Toast.LENGTH_SHORT).show()
                    }
                }
            }

            // Dismiss immediately with zero save spinner wait
            finish()
            overrideNoAnim()
        }
    }

    override fun onDestroy() {
        if (isFinishing && !ownershipTransferred) {
            CaptureStore.consumeAndRecyclePendingPartialBitmap()
        }
        super.onDestroy()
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
}

private fun cropSelectionBitmap(source: Bitmap, norm: Rect, shape: SelectionShape): Bitmap? {
    if (source.isRecycled) return null
    val left = (norm.left * source.width).roundToInt().coerceIn(0, source.width - 1)
    val top = (norm.top * source.height).roundToInt().coerceIn(0, source.height - 1)
    val right = (norm.right * source.width).roundToInt().coerceIn(left + 1, source.width)
    val bottom = (norm.bottom * source.height).roundToInt().coerceIn(top + 1, source.height)
    val w = (right - left).coerceAtLeast(1)
    val h = (bottom - top).coerceAtLeast(1)

    return try {
        val rectCrop = Bitmap.createBitmap(source, left, top, w, h)
        if (shape == SelectionShape.RECTANGLE) {
            rectCrop
        } else {
            // Render crisp anti-aliased transparent oval/circle PNG
            val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
            }
            canvas.drawOval(RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(rectCrop, 0f, 0f, paint)
            rectCrop.recycle()
            output
        }
    } catch (_: Exception) {
        null
    }
}

private fun computeFitBounds(viewSize: IntSize, bitmapW: Int, bitmapH: Int): Rect {
    if (viewSize.width <= 0 || viewSize.height <= 0 || bitmapW <= 0 || bitmapH <= 0) {
        return Rect.Zero
    }
    val vw = viewSize.width.toFloat()
    val vh = viewSize.height.toFloat()
    val scale = min(vw / bitmapW.toFloat(), vh / bitmapH.toFloat())
    val drawW = bitmapW * scale
    val drawH = bitmapH * scale
    val offsetX = (vw - drawW) / 2f
    val offsetY = (vh - drawH) / 2f
    return Rect(offsetX, offsetY, offsetX + drawW, offsetY + drawH)
}

@Composable
private fun PartialCaptureScreen(
    bitmap: Bitmap,
    onTickHaptic: () -> Unit,
    onCancel: () -> Unit,
    onSaveCrop: (Rect, SelectionShape) -> Unit,
) {
    BackHandler(onBack = onCancel)

    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val imageBounds = remember(viewSize, bitmap.width, bitmap.height) {
        computeFitBounds(viewSize, bitmap.width, bitmap.height)
    }

    var selectedShape by remember { mutableStateOf(SelectionShape.RECTANGLE) }
    var selection by remember { mutableStateOf<Rect?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    var activeHandle by remember { mutableStateOf(DragHandle.NONE) }
    var newShapeAnchor by remember { mutableStateOf(Offset.Zero) }
    var activeTouchPos by remember { mutableStateOf<Offset?>(null) }
    var saving by remember { mutableStateOf(false) }

    val minFraction = 0.05f
    val isResizingHandle = isDragging && activeHandle != DragHandle.NONE &&
        activeHandle != DragHandle.MOVE && activeHandle != DragHandle.NEW_SHAPE

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .onSizeChanged { viewSize = it }
            .pointerInput(imageBounds) {
                if (imageBounds.width <= 0f || imageBounds.height <= 0f) return@pointerInput
                val iw = imageBounds.width
                val ih = imageBounds.height
                val il = imageBounds.left
                val it = imageBounds.top
                val hitRadius = 38.dp.toPx()

                detectDragGestures(
                    onDragStart = { start ->
                        isDragging = true
                        activeTouchPos = start
                        val current = selection
                        if (current == null) {
                            activeHandle = DragHandle.NEW_SHAPE
                            newShapeAnchor = Offset(
                                ((start.x - il) / iw).coerceIn(0f, 1f),
                                ((start.y - it) / ih).coerceIn(0f, 1f),
                            )
                        } else {
                            val rectPx = Rect(
                                left = il + current.left * iw,
                                top = it + current.top * ih,
                                right = il + current.right * iw,
                                bottom = it + current.bottom * ih,
                            )
                            val detected = detectHandle(start, rectPx, hitRadius)
                            activeHandle = detected
                            if (detected == DragHandle.NEW_SHAPE) {
                                newShapeAnchor = Offset(
                                    ((start.x - il) / iw).coerceIn(0f, 1f),
                                    ((start.y - it) / ih).coerceIn(0f, 1f),
                                )
                            } else {
                                onTickHaptic()
                            }
                        }
                    },
                    onDragEnd = {
                        isDragging = false
                        activeHandle = DragHandle.NONE
                        activeTouchPos = null
                    },
                    onDragCancel = {
                        isDragging = false
                        activeHandle = DragHandle.NONE
                        activeTouchPos = null
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        activeTouchPos = change.position
                        val dx = dragAmount.x / iw
                        val dy = dragAmount.y / ih

                        if (activeHandle == DragHandle.NEW_SHAPE) {
                            val nx = ((change.position.x - il) / iw).coerceIn(0f, 1f)
                            val ny = ((change.position.y - it) / ih).coerceIn(0f, 1f)
                            val l = min(newShapeAnchor.x, nx)
                            val r = max(newShapeAnchor.x, nx)
                            val t = min(newShapeAnchor.y, ny)
                            val b = max(newShapeAnchor.y, ny)
                            if (r - l >= minFraction && b - t >= minFraction) {
                                selection = Rect(l, t, r, b)
                            }
                            return@detectDragGestures
                        }

                        val cur = selection ?: return@detectDragGestures
                        selection = when (activeHandle) {
                            DragHandle.MOVE -> {
                                val rw = cur.width
                                val rh = cur.height
                                val nl = (cur.left + dx).coerceIn(0f, 1f - rw)
                                val nt = (cur.top + dy).coerceIn(0f, 1f - rh)
                                Rect(nl, nt, nl + rw, nt + rh)
                            }
                            DragHandle.TOP_LEFT -> Rect(
                                left = (cur.left + dx).coerceIn(0f, cur.right - minFraction),
                                top = (cur.top + dy).coerceIn(0f, cur.bottom - minFraction),
                                right = cur.right,
                                bottom = cur.bottom,
                            )
                            DragHandle.TOP_RIGHT -> Rect(
                                left = cur.left,
                                top = (cur.top + dy).coerceIn(0f, cur.bottom - minFraction),
                                right = (cur.right + dx).coerceIn(cur.left + minFraction, 1f),
                                bottom = cur.bottom,
                            )
                            DragHandle.BOTTOM_LEFT -> Rect(
                                left = (cur.left + dx).coerceIn(0f, cur.right - minFraction),
                                top = cur.top,
                                right = cur.right,
                                bottom = (cur.bottom + dy).coerceIn(cur.top + minFraction, 1f),
                            )
                            DragHandle.BOTTOM_RIGHT -> Rect(
                                left = cur.left,
                                top = cur.top,
                                right = (cur.right + dx).coerceIn(cur.left + minFraction, 1f),
                                bottom = (cur.bottom + dy).coerceIn(cur.top + minFraction, 1f),
                            )
                            DragHandle.LEFT -> Rect(
                                left = (cur.left + dx).coerceIn(0f, cur.right - minFraction),
                                top = cur.top,
                                right = cur.right,
                                bottom = cur.bottom,
                            )
                            DragHandle.RIGHT -> Rect(
                                left = cur.left,
                                top = cur.top,
                                right = (cur.right + dx).coerceIn(cur.left + minFraction, 1f),
                                bottom = cur.bottom,
                            )
                            DragHandle.TOP -> Rect(
                                left = cur.left,
                                top = (cur.top + dy).coerceIn(0f, cur.bottom - minFraction),
                                right = cur.right,
                                bottom = cur.bottom,
                            )
                            DragHandle.BOTTOM -> Rect(
                                left = cur.left,
                                top = cur.top,
                                right = cur.right,
                                bottom = (cur.bottom + dy).coerceIn(cur.top + minFraction, 1f),
                            )
                            else -> cur
                        }
                    },
                )
            },
    ) {
        // Frozen captured screen frame (zero stretching)
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )

        val currentSelection = selection
        if (currentSelection == null) {
            // Dimmed overlay + looping animated drag demo showing how to draw the selected shape
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xAE000000)),
            )
            PartialDemoOverlay(
                shape = selectedShape,
                imageBounds = imageBounds,
            )
        } else {
            PartialActiveSelectionCanvas(
                bitmap = imageBitmap,
                imageBounds = imageBounds,
                selection = currentSelection,
                shape = selectedShape,
                isResizing = isResizingHandle,
                activeTouchPos = activeTouchPos,
                showLoupe = isResizingHandle,
            )
        }

        // Top controls bar: X (left) + optional W×H px badge + Save (right, once selection exists)
        AnimatedVisibility(
            visible = !isDragging,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                // Top-left Cancel / X button
                CircleIconControl(
                    painter = rememberVectorPainter(Icons.Rounded.Close),
                    contentDescription = stringResource(R.string.partial_cd_close),
                    backgroundColor = OverlayControlBg,
                    borderColor = OverlayControlBorder,
                    onClick = onCancel,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .testTag("partial_cancel_button"),
                )

                // Center subtle live dimensions pill (only when a selection is drawn)
                if (currentSelection != null) {
                    val pxW = ((currentSelection.right - currentSelection.left) * bitmap.width)
                        .roundToInt().coerceAtLeast(1)
                    val pxH = ((currentSelection.bottom - currentSelection.top) * bitmap.height)
                        .roundToInt().coerceAtLeast(1)
                    Surface(
                        color = OverlayControlBg,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .border(1.dp, OverlayControlBorder, RoundedCornerShape(20.dp)),
                    ) {
                        Text(
                            text = "$pxW × $pxH px",
                            color = PureWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }

                // Top-right Save button (appears cleanly once a selection exists)
                if (currentSelection != null) {
                    CircleIconControl(
                        painter = painterResource(R.drawable.ic_save_shot),
                        contentDescription = stringResource(R.string.partial_cd_save),
                        backgroundColor = AccentBlue,
                        borderColor = Color.Transparent,
                        onClick = {
                            if (!saving) {
                                saving = true
                                onSaveCrop(currentSelection, selectedShape)
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .testTag("partial_confirm_button"),
                    )
                }
            }
        }

        // Bottom controls (hidden while dragging):
        // - Before selection: Rectangle & Circle shape selector (NO third/random freeform button)
        // - After selection: Single circular Reset button (NO Edit, NO Share)
        AnimatedVisibility(
            visible = !isDragging,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
        ) {
            if (currentSelection == null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ShapeSelectorCircle(
                        painter = painterResource(R.drawable.ic_shape_rect),
                        contentDescription = stringResource(R.string.partial_shape_rectangle),
                        selected = selectedShape == SelectionShape.RECTANGLE,
                        onClick = {
                            if (selectedShape != SelectionShape.RECTANGLE) {
                                selectedShape = SelectionShape.RECTANGLE
                                onTickHaptic()
                            }
                        },
                        testTag = "partial_shape_rect_button",
                    )
                    ShapeSelectorCircle(
                        painter = painterResource(R.drawable.ic_shape_circle),
                        contentDescription = stringResource(R.string.partial_shape_circle),
                        selected = selectedShape == SelectionShape.CIRCLE,
                        onClick = {
                            if (selectedShape != SelectionShape.CIRCLE) {
                                selectedShape = SelectionShape.CIRCLE
                                onTickHaptic()
                            }
                        },
                        testTag = "partial_shape_circle_button",
                    )
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            selection = null
                            onTickHaptic()
                        }
                        .testTag("partial_reset_button"),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(OverlayControlBg)
                            .border(1.dp, OverlayControlBorder, CircleShape),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_reset_circle),
                            contentDescription = stringResource(R.string.partial_cd_reset),
                            tint = PureWhite,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.partial_reset),
                        style = MaterialTheme.typography.labelMedium,
                        color = PureWhite,
                    )
                }
            }
        }
    }
}

@Composable
private fun CircleIconControl(
    painter: Painter,
    contentDescription: String,
    backgroundColor: Color,
    borderColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(backgroundColor)
            .border(1.dp, borderColor, CircleShape)
            .clickable(onClick = onClick),
    ) {
        Icon(
            painter = painter,
            contentDescription = contentDescription,
            tint = PureWhite,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun ShapeSelectorCircle(
    painter: Painter,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(if (selected) AccentBlue else OverlayControlBg)
            .border(
                width = 1.5.dp,
                color = if (selected) PureWhite.copy(alpha = 0.25f) else OverlayControlBorder,
                shape = CircleShape,
            )
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Icon(
            painter = painter,
            contentDescription = contentDescription,
            tint = PureWhite,
            modifier = Modifier.size(26.dp),
        )
    }
}

private fun detectHandle(point: Offset, rect: Rect, hitRadius: Float): DragHandle {
    fun near(x1: Float, y1: Float, x2: Float, y2: Float): Boolean =
        abs(x1 - x2) <= hitRadius && abs(y1 - y2) <= hitRadius

    return when {
        near(point.x, point.y, rect.left, rect.top) -> DragHandle.TOP_LEFT
        near(point.x, point.y, rect.right, rect.top) -> DragHandle.TOP_RIGHT
        near(point.x, point.y, rect.left, rect.bottom) -> DragHandle.BOTTOM_LEFT
        near(point.x, point.y, rect.right, rect.bottom) -> DragHandle.BOTTOM_RIGHT
        abs(point.x - rect.left) <= hitRadius && point.y in rect.top..rect.bottom -> DragHandle.LEFT
        abs(point.x - rect.right) <= hitRadius && point.y in rect.top..rect.bottom -> DragHandle.RIGHT
        abs(point.y - rect.top) <= hitRadius && point.x in rect.left..rect.right -> DragHandle.TOP
        abs(point.y - rect.bottom) <= hitRadius && point.x in rect.left..rect.right -> DragHandle.BOTTOM
        rect.contains(point) -> DragHandle.MOVE
        else -> DragHandle.NEW_SHAPE
    }
}
