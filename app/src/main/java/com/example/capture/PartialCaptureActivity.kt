package com.example.capture

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.example.R
import com.example.ScreenshotsApp
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.PureWhite
import com.example.ui.theme.ScreenshotsTheme
import com.example.ui.theme.SolidDivider
import kotlinx.coroutines.Dispatchers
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
    NEW_RECT,
}

class PartialCaptureActivity : ComponentActivity() {

    private var saving = false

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

        // Lock orientation to match the captured bitmap so mid-crop rotation never misaligns selection
        requestedOrientation = if (sourceBitmap.width > sourceBitmap.height) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }

        setContent {
            ScreenshotsTheme {
                PartialCaptureScreen(
                    bitmap = sourceBitmap,
                    onCancel = {
                        if (!saving) {
                            CaptureStore.consumeAndRecyclePendingPartialBitmap()
                            finish()
                            overrideNoAnim()
                        }
                    },
                    onConfirmCrop = { normalizedRect ->
                        if (!saving) {
                            saving = true
                            saveCroppedSelection(sourceBitmap, normalizedRect)
                        }
                    },
                )
            }
        }
    }

    private fun saveCroppedSelection(source: Bitmap, norm: Rect) {
        lifecycleScope.launch {
            val app = ScreenshotsApp.instance
            val settings = app.settingsRepository.getCurrentSettings()

            val cropped = withContext(Dispatchers.Default) {
                if (source.isRecycled) return@withContext null
                val left = (norm.left * source.width).roundToInt().coerceIn(0, source.width - 1)
                val top = (norm.top * source.height).roundToInt().coerceIn(0, source.height - 1)
                val right = (norm.right * source.width).roundToInt().coerceIn(left + 1, source.width)
                val bottom = (norm.bottom * source.height).roundToInt().coerceIn(top + 1, source.height)
                try {
                    Bitmap.createBitmap(source, left, top, right - left, bottom - top)
                } catch (_: Exception) {
                    null
                }
            }

            if (cropped == null) {
                saving = false
                Toast.makeText(this@PartialCaptureActivity, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
                CaptureStore.consumeAndRecyclePendingPartialBitmap()
                finish()
                return@launch
            }

            app.feedbackHelper.playShutterSound(settings.screenshotSoundEnabled)
            app.feedbackHelper.vibrateCapture(settings.hapticFeedbackEnabled)

            val saved = MediaStoreHelper.saveScreenshotPng(this@PartialCaptureActivity, cropped)
            if (saved != null) {
                if (settings.floatingPreviewEnabled) {
                    app.floatingPreviewManager.show(
                        screenshot = saved,
                        fullBitmap = cropped,
                        durationMs = settings.previewDuration.millis,
                        hapticEnabled = settings.hapticFeedbackEnabled,
                    )
                } else {
                    Toast.makeText(this@PartialCaptureActivity, R.string.msg_saved, Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(this@PartialCaptureActivity, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
            }

            if (cropped !== source && !cropped.isRecycled) {
                cropped.recycle()
            }
            CaptureStore.consumeAndRecyclePendingPartialBitmap()
            finish()
            overrideNoAnim()
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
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

/**
 * Computes the exact rendered rectangle of a bitmap drawn with ContentScale.Fit inside viewSize.
 */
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
    onCancel: () -> Unit,
    onConfirmCrop: (Rect) -> Unit,
) {
    BackHandler(onBack = onCancel)

    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val imageBounds = remember(viewSize, bitmap.width, bitmap.height) {
        computeFitBounds(viewSize, bitmap.width, bitmap.height)
    }

    // Normalized selection relative strictly to `imageBounds` (0f..1f)
    var selection by remember { mutableStateOf(Rect(0.12f, 0.24f, 0.88f, 0.62f)) }
    var activeHandle by remember { mutableStateOf(DragHandle.NONE) }
    var newRectAnchor by remember { mutableStateOf(Offset.Zero) }
    var isSaving by remember { mutableStateOf(false) }

    val minFraction = 0.08f
    val pxWidth = ((selection.right - selection.left) * bitmap.width).roundToInt().coerceAtLeast(1)
    val pxHeight = ((selection.bottom - selection.top) * bitmap.height).roundToInt().coerceAtLeast(1)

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
                val hitRadius = 30.dp.toPx()

                detectDragGestures(
                    onDragStart = { start ->
                        val rectPx = Rect(
                            left = il + selection.left * iw,
                            top = it + selection.top * ih,
                            right = il + selection.right * iw,
                            bottom = it + selection.bottom * ih,
                        )
                        activeHandle = detectHandle(start, rectPx, hitRadius)
                        if (activeHandle == DragHandle.NEW_RECT) {
                            newRectAnchor = Offset(
                                ((start.x - il) / iw).coerceIn(0f, 1f),
                                ((start.y - it) / ih).coerceIn(0f, 1f),
                            )
                        }
                    },
                    onDragEnd = { activeHandle = DragHandle.NONE },
                    onDragCancel = { activeHandle = DragHandle.NONE },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val dx = dragAmount.x / iw
                        val dy = dragAmount.y / ih
                        val cur = selection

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
                            DragHandle.NEW_RECT -> {
                                val nx = ((change.position.x - il) / iw).coerceIn(0f, 1f)
                                val ny = ((change.position.y - it) / ih).coerceIn(0f, 1f)
                                val l = min(newRectAnchor.x, nx)
                                val r = max(newRectAnchor.x, nx)
                                val t = min(newRectAnchor.y, ny)
                                val b = max(newRectAnchor.y, ny)
                                if (r - l >= minFraction && b - t >= minFraction) {
                                    Rect(l, t, r, b)
                                } else {
                                    cur
                                }
                            }
                            DragHandle.NONE -> cur
                        }
                    },
                )
            },
    ) {
        // Aspect-ratio-accurate frozen screen frame (zero stretching!)
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )

        // Solid dim scrim outside selection mapped strictly to imageBounds
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (imageBounds.width <= 0f || imageBounds.height <= 0f) return@Canvas
            val l = imageBounds.left + selection.left * imageBounds.width
            val t = imageBounds.top + selection.top * imageBounds.height
            val r = imageBounds.left + selection.right * imageBounds.width
            val b = imageBounds.top + selection.bottom * imageBounds.height
            val dimColor = Color(0xAA000000)

            drawRect(dimColor, Offset.Zero, Size(size.width, t))
            drawRect(dimColor, Offset(0f, b), Size(size.width, size.height - b))
            drawRect(dimColor, Offset(0f, t), Size(l, b - t))
            drawRect(dimColor, Offset(r, t), Size(size.width - r, b - t))

            drawRect(
                color = PureWhite,
                topLeft = Offset(l, t),
                size = Size(r - l, b - t),
                style = Stroke(width = 2.dp.toPx()),
            )

            val cornerLen = 22.dp.toPx()
            val cornerStroke = 5.dp.toPx()

            drawLine(AccentBlue, Offset(l, t), Offset(l + cornerLen, t), cornerStroke)
            drawLine(AccentBlue, Offset(l, t), Offset(l, t + cornerLen), cornerStroke)
            drawLine(AccentBlue, Offset(r, t), Offset(r - cornerLen, t), cornerStroke)
            drawLine(AccentBlue, Offset(r, t), Offset(r, t + cornerLen), cornerStroke)
            drawLine(AccentBlue, Offset(l, b), Offset(l + cornerLen, b), cornerStroke)
            drawLine(AccentBlue, Offset(l, b), Offset(l, b - cornerLen), cornerStroke)
            drawLine(AccentBlue, Offset(r, b), Offset(r - cornerLen, b), cornerStroke)
            drawLine(AccentBlue, Offset(r, b), Offset(r, b - cornerLen), cornerStroke)

            val barHalf = 14.dp.toPx()
            val midX = (l + r) / 2f
            val midY = (t + b) / 2f
            drawLine(AccentBlue, Offset(midX - barHalf, t), Offset(midX + barHalf, t), cornerStroke)
            drawLine(AccentBlue, Offset(midX - barHalf, b), Offset(midX + barHalf, b), cornerStroke)
            drawLine(AccentBlue, Offset(l, midY - barHalf), Offset(l, midY + barHalf), cornerStroke)
            drawLine(AccentBlue, Offset(r, midY - barHalf), Offset(r, midY + barHalf), cornerStroke)
        }

        // Top live dimensions & hint badge
        Surface(
            color = CharcoalSurface,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 12.dp)
                .border(1.dp, SolidDivider, RoundedCornerShape(20.dp)),
        ) {
            Text(
                text = "$pxWidth × $pxHeight px  •  ${stringResource(R.string.partial_hint)}",
                color = PureWhite,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }

        // Bottom solid Cancel / Confirm action bar
        Surface(
            color = CharcoalSurface,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 20.dp)
                .border(1.dp, SolidDivider, RoundedCornerShape(28.dp)),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                TextButton(
                    onClick = onCancel,
                    enabled = !isSaving,
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = CharcoalElevated,
                        contentColor = PureWhite,
                    ),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.testTag("partial_cancel_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.partial_cancel),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }

                Button(
                    onClick = {
                        isSaving = true
                        onConfirmCrop(selection)
                    },
                    enabled = !isSaving,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentBlue,
                        contentColor = PureWhite,
                    ),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.testTag("partial_confirm_button"),
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            color = PureWhite,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.partial_confirm),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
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
        else -> DragHandle.NEW_RECT
    }
}
