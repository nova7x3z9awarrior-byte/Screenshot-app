package com.example.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.PureWhite
import kotlin.math.min
import kotlin.math.roundToInt

enum class SelectionShape {
    RECTANGLE,
    CIRCLE,
}

private val DimScrimColor = Color(0xAE000000)
private val DemoFillColor = Color(0x30FFFFFF)

/**
 * Looping animated drag demo shown on top of the dimmed screen before the user draws.
 * Matches the selected shape (Rectangle or Circle) and vanishes on first touch.
 */
@Composable
fun PartialDemoOverlay(
    shape: SelectionShape,
    imageBounds: Rect,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "partial_drag_demo")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "demo_phase",
    )

    val density = LocalDensity.current
    val dashEffect = remember(density) {
        with(density) {
            PathEffect.dashPathEffect(floatArrayOf(12.dp.toPx(), 7.dp.toPx()), 0f)
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        if (imageBounds.width <= 0f || imageBounds.height <= 0f) return@Canvas

        // Timeline: 0..0.48 drag out, 0.48..0.72 hold, 0.72..0.88 fade out, 0.88..1.0 pause
        val rawDrag = ((phase - 0.04f) / 0.44f).coerceIn(0f, 1f)
        // Cubic ease-out for natural finger movement
        val inv = 1f - rawDrag
        val dragProgress = 1f - inv * inv * inv

        val alpha = when {
            phase < 0.04f -> phase / 0.04f
            phase <= 0.72f -> 1f
            phase <= 0.88f -> 1f - (phase - 0.72f) / 0.16f
            else -> 0f
        }.coerceIn(0f, 1f)

        if (alpha <= 0.01f) return@Canvas

        val side = min(imageBounds.width, imageBounds.height) * 0.42f
        val cx = imageBounds.center.x
        val cy = imageBounds.center.y - imageBounds.height * 0.04f
        val startX = cx - side / 2f
        val startY = cy - side / 2f
        val minPreviewSize = side * 0.18f
        val curW = minPreviewSize + (side - minPreviewSize) * dragProgress
        val curH = minPreviewSize + (side - minPreviewSize) * dragProgress
        val rect = Rect(startX, startY, startX + curW, startY + curH)

        if (shape == SelectionShape.RECTANGLE) {
            drawRect(
                color = DemoFillColor.copy(alpha = DemoFillColor.alpha * alpha),
                topLeft = rect.topLeft,
                size = rect.size,
            )
            drawRect(
                color = PureWhite.copy(alpha = 0.78f * alpha),
                topLeft = rect.topLeft,
                size = rect.size,
                style = Stroke(width = 1.6.dp.toPx(), pathEffect = dashEffect),
            )
            drawCornerBrackets(
                rect = rect,
                color = PureWhite.copy(alpha = alpha),
                bracketLen = (min(curW, curH) * 0.24f).coerceAtMost(24.dp.toPx()),
                strokeWidth = 3.5.dp.toPx(),
            )
        } else {
            drawOval(
                color = DemoFillColor.copy(alpha = DemoFillColor.alpha * alpha),
                topLeft = rect.topLeft,
                size = rect.size,
            )
            drawOval(
                color = PureWhite.copy(alpha = 0.9f * alpha),
                topLeft = rect.topLeft,
                size = rect.size,
                style = Stroke(width = 2.dp.toPx(), pathEffect = dashEffect),
            )
            drawOvalEdgeTicks(
                rect = rect,
                color = PureWhite.copy(alpha = alpha),
                strokeWidth = 3.dp.toPx(),
                tickLen = 10.dp.toPx(),
            )
        }

        // Animated white touch dot + soft outer ring at the bottom-right dragging tip
        val tip = Offset(rect.right, rect.bottom)
        drawCircle(
            color = PureWhite.copy(alpha = 0.28f * alpha),
            radius = 20.dp.toPx(),
            center = tip,
        )
        drawCircle(
            color = PureWhite.copy(alpha = alpha),
            radius = 10.dp.toPx(),
            center = tip,
        )
    }
}

/**
 * Renders the dimmed scrim with a crystal-clear cutout for the active selection (rectangle or oval),
 * crisp white dashed edges + corner brackets, optional alignment grid while resizing,
 * and a pixel-accurate magnifying loupe offset away from the user's finger.
 */
@Composable
fun PartialActiveSelectionCanvas(
    bitmap: ImageBitmap,
    imageBounds: Rect,
    selection: Rect,
    shape: SelectionShape,
    isResizing: Boolean,
    activeTouchPos: Offset?,
    showLoupe: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val dashEffect = remember(density) {
        with(density) {
            PathEffect.dashPathEffect(floatArrayOf(14.dp.toPx(), 8.dp.toPx()), 0f)
        }
    }
    val gridClipPath = remember { Path() }
    val loupeClipPath = remember { Path() }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen),
    ) {
        if (imageBounds.width <= 0f || imageBounds.height <= 0f) return@Canvas

        val l = imageBounds.left + selection.left * imageBounds.width
        val t = imageBounds.top + selection.top * imageBounds.height
        val r = imageBounds.left + selection.right * imageBounds.width
        val b = imageBounds.top + selection.bottom * imageBounds.height
        val rect = Rect(l, t, r, b)

        // 1. Full dim scrim
        drawRect(color = DimScrimColor, topLeft = Offset.Zero, size = size)

        // 2. Clear out the exact selected shape so the screenshot underneath shines through un-dimmed
        if (shape == SelectionShape.RECTANGLE) {
            drawRect(
                color = Color.Transparent,
                topLeft = rect.topLeft,
                size = rect.size,
                blendMode = BlendMode.Clear,
            )
        } else {
            drawOval(
                color = Color.Transparent,
                topLeft = rect.topLeft,
                size = rect.size,
                blendMode = BlendMode.Clear,
            )
        }

        // 3. Subtle rule-of-thirds grid only while resizing
        if (isResizing && rect.width > 40f && rect.height > 40f) {
            val gridColor = PureWhite.copy(alpha = 0.28f)
            val gridStroke = 1.dp.toPx()
            val thirdW = rect.width / 3f
            val thirdH = rect.height / 3f
            gridClipPath.reset()
            if (shape == SelectionShape.RECTANGLE) {
                gridClipPath.addRect(rect)
            } else {
                gridClipPath.addOval(rect)
            }
            clipPath(gridClipPath) {
                drawLine(gridColor, Offset(l + thirdW, t), Offset(l + thirdW, b), gridStroke)
                drawLine(gridColor, Offset(l + thirdW * 2f, t), Offset(l + thirdW * 2f, b), gridStroke)
                drawLine(gridColor, Offset(l, t + thirdH), Offset(r, t + thirdH), gridStroke)
                drawLine(gridColor, Offset(l, t + thirdH * 2f), Offset(r, t + thirdH * 2f), gridStroke)
            }
        }

        // 4. Crisp white dashed border + solid white brackets matching the reference video
        if (shape == SelectionShape.RECTANGLE) {
            drawRect(
                color = PureWhite.copy(alpha = 0.88f),
                topLeft = rect.topLeft,
                size = rect.size,
                style = Stroke(width = 1.8.dp.toPx(), pathEffect = dashEffect),
            )
            val bracketLen = min(22.dp.toPx(), min(rect.width, rect.height) * 0.3f)
            drawCornerBrackets(
                rect = rect,
                color = PureWhite,
                bracketLen = bracketLen,
                strokeWidth = 4.dp.toPx(),
            )
        } else {
            drawOval(
                color = PureWhite.copy(alpha = 0.92f),
                topLeft = rect.topLeft,
                size = rect.size,
                style = Stroke(width = 2.dp.toPx(), pathEffect = dashEffect),
            )
            drawOvalEdgeTicks(
                rect = rect,
                color = PureWhite,
                strokeWidth = 3.8.dp.toPx(),
                tickLen = 12.dp.toPx(),
            )
            // Subtle thin corner drag handles so bounding-box resizing feels effortless
            val dotRadius = 4.dp.toPx()
            drawCircle(PureWhite.copy(alpha = 0.72f), dotRadius, Offset(l, t))
            drawCircle(PureWhite.copy(alpha = 0.72f), dotRadius, Offset(r, t))
            drawCircle(PureWhite.copy(alpha = 0.72f), dotRadius, Offset(l, b))
            drawCircle(PureWhite.copy(alpha = 0.72f), dotRadius, Offset(r, b))
        }

        // 5. Pixel-accurate magnifier loupe offset away from the user's finger when resizing
        if (showLoupe && activeTouchPos != null) {
            drawMagnifierLoupe(
                bitmap = bitmap,
                imageBounds = imageBounds,
                touchPos = activeTouchPos,
                loupeClipPath = loupeClipPath,
            )
        }
    }
}

private fun DrawScope.drawCornerBrackets(
    rect: Rect,
    color: Color,
    bracketLen: Float,
    strokeWidth: Float,
) {
    val l = rect.left
    val t = rect.top
    val r = rect.right
    val b = rect.bottom
    val cap = StrokeCap.Square

    drawLine(color, Offset(l, t), Offset(l + bracketLen, t), strokeWidth, cap)
    drawLine(color, Offset(l, t), Offset(l, t + bracketLen), strokeWidth, cap)

    drawLine(color, Offset(r, t), Offset(r - bracketLen, t), strokeWidth, cap)
    drawLine(color, Offset(r, t), Offset(r, t + bracketLen), strokeWidth, cap)

    drawLine(color, Offset(l, b), Offset(l + bracketLen, b), strokeWidth, cap)
    drawLine(color, Offset(l, b), Offset(l, b - bracketLen), strokeWidth, cap)

    drawLine(color, Offset(r, b), Offset(r - bracketLen, b), strokeWidth, cap)
    drawLine(color, Offset(r, b), Offset(r, b - bracketLen), strokeWidth, cap)
}

private fun DrawScope.drawOvalEdgeTicks(
    rect: Rect,
    color: Color,
    strokeWidth: Float,
    tickLen: Float,
) {
    val half = tickLen / 2f
    val mx = rect.center.x
    val my = rect.center.y
    val cap = StrokeCap.Round

    drawLine(color, Offset(mx - half, rect.top), Offset(mx + half, rect.top), strokeWidth, cap)
    drawLine(color, Offset(mx - half, rect.bottom), Offset(mx + half, rect.bottom), strokeWidth, cap)
    drawLine(color, Offset(rect.left, my - half), Offset(rect.left, my + half), strokeWidth, cap)
    drawLine(color, Offset(rect.right, my - half), Offset(rect.right, my + half), strokeWidth, cap)
}

private fun DrawScope.drawMagnifierLoupe(
    bitmap: ImageBitmap,
    imageBounds: Rect,
    touchPos: Offset,
    loupeClipPath: Path,
) {
    val radius = 44.dp.toPx()
    val diameter = radius * 2f
    val verticalGap = 76.dp.toPx()

    val cx = touchPos.x.coerceIn(radius + 12.dp.toPx(), size.width - radius - 12.dp.toPx())
    val cy = if (touchPos.y - verticalGap - radius > 24.dp.toPx()) {
        touchPos.y - verticalGap
    } else {
        touchPos.y + verticalGap
    }
    val center = Offset(cx, cy)

    val normX = ((touchPos.x - imageBounds.left) / imageBounds.width).coerceIn(0f, 1f)
    val normY = ((touchPos.y - imageBounds.top) / imageBounds.height).coerceIn(0f, 1f)
    val srcCenterX = normX * bitmap.width
    val srcCenterY = normY * bitmap.height

    val zoom = 2.4f
    val srcHalfW = (bitmap.width / imageBounds.width) * (radius / zoom)
    val srcHalfH = (bitmap.height / imageBounds.height) * (radius / zoom)

    val srcLeft = (srcCenterX - srcHalfW).roundToInt().coerceIn(0, (bitmap.width - 1).coerceAtLeast(0))
    val srcTop = (srcCenterY - srcHalfH).roundToInt().coerceIn(0, (bitmap.height - 1).coerceAtLeast(0))
    val srcW = (srcHalfW * 2f).roundToInt().coerceIn(1, bitmap.width - srcLeft)
    val srcH = (srcHalfH * 2f).roundToInt().coerceIn(1, bitmap.height - srcTop)

    loupeClipPath.reset()
    loupeClipPath.addOval(Rect(center.x - radius, center.y - radius, center.x + radius, center.y + radius))

    drawCircle(color = Color.Black, radius = radius + 2.dp.toPx(), center = center)
    clipPath(loupeClipPath) {
        drawImage(
            image = bitmap,
            srcOffset = IntOffset(srcLeft, srcTop),
            srcSize = IntSize(srcW, srcH),
            dstOffset = IntOffset((center.x - radius).roundToInt(), (center.y - radius).roundToInt()),
            dstSize = IntSize(diameter.roundToInt(), diameter.roundToInt()),
        )
        // Crosshair
        val crossLen = 9.dp.toPx()
        val crossStroke = 1.5.dp.toPx()
        drawLine(AccentBlue, Offset(center.x - crossLen, center.y), Offset(center.x + crossLen, center.y), crossStroke)
        drawLine(AccentBlue, Offset(center.x, center.y - crossLen), Offset(center.x, center.y + crossLen), crossStroke)
    }
    drawRoundRect(
        color = PureWhite,
        topLeft = Offset(center.x - radius, center.y - radius),
        size = Size(diameter, diameter),
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = 2.5.dp.toPx()),
    )
}
