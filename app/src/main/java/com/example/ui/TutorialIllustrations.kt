package com.example.ui

import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.DeleteRed
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SolidDivider
import com.example.ui.theme.SubtleGray

/**
 * Shared solid flat phone chassis used across all four tutorial slides.
 */
private fun DrawScope.drawPhoneFrame(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
) {
    val bodyRadius = width * 0.14f
    val bezel = width * 0.045f

    // Solid outer frame
    drawRoundRect(
        color = CharcoalSurface,
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = CornerRadius(bodyRadius, bodyRadius),
    )
    drawRoundRect(
        color = SolidDivider,
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = CornerRadius(bodyRadius, bodyRadius),
        style = Stroke(width = 3f),
    )

    // Pure black inner screen
    val screenL = left + bezel
    val screenT = top + bezel * 1.15f
    val screenW = width - bezel * 2
    val screenH = height - bezel * 2.3f
    drawRoundRect(
        color = AmoledBlack,
        topLeft = Offset(screenL, screenT),
        size = Size(screenW, screenH),
        cornerRadius = CornerRadius(bodyRadius * 0.72f, bodyRadius * 0.72f),
    )

    // Minimal top camera dot
    drawCircle(
        color = SubtleGray,
        radius = width * 0.02f,
        center = Offset(left + width / 2f, screenT + bezel * 0.85f),
    )
}

/**
 * Slide 1: Partial Screenshot — Phone with 3 fingers long-pressing & forming a selection box.
 */
@Composable
fun PartialTutorialIllustration(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "partial_anim")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "partial_progress",
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val phoneW = size.width * 0.50f
        val phoneH = size.height * 0.86f
        val left = (size.width - phoneW) / 2f
        val top = (size.height - phoneH) / 2f
        val pad = phoneW * 0.12f

        drawPhoneFrame(left, top, phoneW, phoneH)

        // Minimal mock UI blocks inside screen (solid flat gray)
        val blockX = left + pad
        val blockW = phoneW - pad * 2
        drawRoundRect(CharcoalSurface, Offset(blockX, top + phoneH * 0.16f), Size(blockW, phoneH * 0.10f), CornerRadius(10f, 10f))
        drawRoundRect(CharcoalSurface, Offset(blockX, top + phoneH * 0.30f), Size(blockW, phoneH * 0.24f), CornerRadius(12f, 12f))
        drawRoundRect(CharcoalSurface, Offset(blockX, top + phoneH * 0.58f), Size(blockW, phoneH * 0.10f), CornerRadius(10f, 10f))
        drawRoundRect(CharcoalSurface, Offset(blockX, top + phoneH * 0.72f), Size(blockW * 0.65f, phoneH * 0.08f), CornerRadius(10f, 10f))

        // Selection box fades/expands cleanly as fingers hold
        val boxAlpha = when {
            progress < 0.25f -> progress / 0.25f
            progress > 0.85f -> (1f - progress) / 0.15f
            else -> 1f
        }.coerceIn(0f, 1f)

        val selL = left + phoneW * 0.10f
        val selT = top + phoneH * 0.28f
        val selW = phoneW * 0.80f
        val selH = phoneH * 0.28f

        drawRoundRect(
            color = AccentBlue.copy(alpha = 0.18f * boxAlpha),
            topLeft = Offset(selL, selT),
            size = Size(selW, selH),
            cornerRadius = CornerRadius(10f, 10f),
        )
        drawRoundRect(
            color = PureWhite.copy(alpha = boxAlpha),
            topLeft = Offset(selL, selT),
            size = Size(selW, selH),
            cornerRadius = CornerRadius(10f, 10f),
            style = Stroke(width = 3f),
        )

        // Bold corner handles
        val cLen = phoneW * 0.10f
        val cStroke = 7f
        val hc = AccentBlue.copy(alpha = boxAlpha)
        drawLine(hc, Offset(selL, selT), Offset(selL + cLen, selT), cStroke, StrokeCap.Round)
        drawLine(hc, Offset(selL, selT), Offset(selL, selT + cLen), cStroke, StrokeCap.Round)
        drawLine(hc, Offset(selL + selW, selT), Offset(selL + selW - cLen, selT), cStroke, StrokeCap.Round)
        drawLine(hc, Offset(selL + selW, selT), Offset(selL + selW, selT + cLen), cStroke, StrokeCap.Round)
        drawLine(hc, Offset(selL, selT + selH), Offset(selL + cLen, selT + selH), cStroke, StrokeCap.Round)
        drawLine(hc, Offset(selL, selT + selH), Offset(selL, selT + selH - cLen), cStroke, StrokeCap.Round)
        drawLine(hc, Offset(selL + selW, selT + selH), Offset(selL + selW - cLen, selT + selH), cStroke, StrokeCap.Round)
        drawLine(hc, Offset(selL + selW, selT + selH), Offset(selL + selW, selT + selH - cLen), cStroke, StrokeCap.Round)

        // Three pulsing finger touch circles holding in the center
        val touchY = top + phoneH * 0.43f
        val spread = phoneW * 0.19f
        val ringScale = 1f + (progress * 0.65f)
        val fingerXPositions = listOf(
            left + phoneW / 2f - spread,
            left + phoneW / 2f,
            left + phoneW / 2f + spread,
        )
        fingerXPositions.forEach { fx ->
            drawCircle(
                color = AccentBlue.copy(alpha = (1f - progress) * 0.5f),
                radius = phoneW * 0.068f * ringScale,
                center = Offset(fx, touchY),
                style = Stroke(width = 3.5f),
            )
            drawCircle(
                color = AccentBlue,
                radius = phoneW * 0.052f,
                center = Offset(fx, touchY),
            )
            drawCircle(
                color = PureWhite,
                radius = phoneW * 0.02f,
                center = Offset(fx, touchY),
            )
        }
    }
}

/**
 * Slide 2: Full-Screen Capture — Three fingers swiping smoothly downward.
 */
@Composable
fun FullScreenTutorialIllustration(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "full_anim")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "full_progress",
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val phoneW = size.width * 0.50f
        val phoneH = size.height * 0.86f
        val left = (size.width - phoneW) / 2f
        val top = (size.height - phoneH) / 2f
        val pad = phoneW * 0.12f

        drawPhoneFrame(left, top, phoneW, phoneH)

        // Inner layout lines
        val blockX = left + pad
        val blockW = phoneW - pad * 2
        drawRoundRect(CharcoalSurface, Offset(blockX, top + phoneH * 0.16f), Size(blockW, phoneH * 0.14f), CornerRadius(12f, 12f))
        drawRoundRect(CharcoalSurface, Offset(blockX, top + phoneH * 0.34f), Size(blockW, phoneH * 0.18f), CornerRadius(12f, 12f))
        drawRoundRect(CharcoalSurface, Offset(blockX, top + phoneH * 0.56f), Size(blockW, phoneH * 0.14f), CornerRadius(12f, 12f))
        drawRoundRect(CharcoalSurface, Offset(blockX, top + phoneH * 0.74f), Size(blockW * 0.72f, phoneH * 0.08f), CornerRadius(10f, 10f))

        // Full screen capture border highlight at end of swipe
        val flashAlpha = if (progress > 0.72f) ((1f - progress) / 0.28f).coerceIn(0f, 1f) else 0f
        if (flashAlpha > 0f) {
            drawRoundRect(
                color = AccentBlue.copy(alpha = flashAlpha),
                topLeft = Offset(left + phoneW * 0.055f, top + phoneH * 0.045f),
                size = Size(phoneW * 0.89f, phoneH * 0.91f),
                cornerRadius = CornerRadius(phoneW * 0.11f, phoneW * 0.11f),
                style = Stroke(width = 6f),
            )
        }

        // Three fingers swiping down
        val startY = top + phoneH * 0.24f
        val endY = top + phoneH * 0.68f
        val swipeT = (progress / 0.75f).coerceIn(0f, 1f)
        val curY = startY + (endY - startY) * swipeT
        val spread = phoneW * 0.19f
        val fingerXPositions = listOf(
            left + phoneW / 2f - spread,
            left + phoneW / 2f,
            left + phoneW / 2f + spread,
        )
        val fingerAlpha = if (progress > 0.82f) ((1f - progress) / 0.18f).coerceIn(0f, 1f) else 1f

        fingerXPositions.forEach { fx ->
            // Motion trail line
            drawLine(
                color = AccentBlue.copy(alpha = 0.55f * fingerAlpha),
                start = Offset(fx, startY),
                end = Offset(fx, curY),
                strokeWidth = phoneW * 0.042f,
                cap = StrokeCap.Round,
            )
            // Downward chevron tip
            drawCircle(
                color = AccentBlue.copy(alpha = fingerAlpha),
                radius = phoneW * 0.054f,
                center = Offset(fx, curY),
            )
            drawCircle(
                color = PureWhite.copy(alpha = fingerAlpha),
                radius = phoneW * 0.02f,
                center = Offset(fx, curY),
            )
        }
    }
}

/**
 * Slide 3: Scrolling Screenshot — Long continuous page moving upward inside capture frame.
 */
@Composable
fun ScrollingTutorialIllustration(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "scroll_anim")
    val scrollProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "scroll_progress",
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val phoneW = size.width * 0.50f
        val phoneH = size.height * 0.86f
        val left = (size.width - phoneW) / 2f
        val top = (size.height - phoneH) / 2f
        val bezel = phoneW * 0.055f

        drawPhoneFrame(left, top, phoneW, phoneH)

        // Clipped scrolling cards inside phone screen
        val screenL = left + bezel
        val screenT = top + bezel * 1.4f
        val screenW = phoneW - bezel * 2
        val screenH = phoneH - bezel * 2.8f
        val rowH = screenH * 0.21f
        val gap = screenH * 0.04f
        val cycle = rowH + gap
        val shift = scrollProgress * cycle

        val clipShape = Path().apply {
            addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    left = screenL,
                    top = screenT,
                    right = screenL + screenW,
                    bottom = screenT + screenH,
                    cornerRadius = CornerRadius(phoneW * 0.10f, phoneW * 0.10f),
                )
            )
        }
        clipPath(clipShape) {
            for (i in 0..6) {
                val y = screenT + i * cycle - shift
                val cardColor = if (i % 2 == 0) CharcoalSurface else CharcoalElevated
                drawRoundRect(
                    color = cardColor,
                    topLeft = Offset(screenL + screenW * 0.08f, y),
                    size = Size(screenW * 0.84f, rowH),
                    cornerRadius = CornerRadius(12f, 12f),
                )
                // Clean placeholder content line inside card
                drawRoundRect(
                    color = SubtleGray,
                    topLeft = Offset(screenL + screenW * 0.16f, y + rowH * 0.30f),
                    size = Size(screenW * 0.45f, rowH * 0.18f),
                    cornerRadius = CornerRadius(6f, 6f),
                )
                drawRoundRect(
                    color = SolidDivider,
                    topLeft = Offset(screenL + screenW * 0.16f, y + rowH * 0.60f),
                    size = Size(screenW * 0.62f, rowH * 0.14f),
                    cornerRadius = CornerRadius(6f, 6f),
                )
            }
        }

        // Dashed vertical blue stitching outline extending downward outside screen
        val stitchBorder = PathEffect.dashPathEffect(floatArrayOf(12f, 9f), 0f)
        drawRoundRect(
            color = AccentBlue,
            topLeft = Offset(screenL - 4f, screenT + 4f),
            size = Size(screenW + 8f, screenH - 8f),
            cornerRadius = CornerRadius(phoneW * 0.10f, phoneW * 0.10f),
            style = Stroke(width = 4.5f, pathEffect = stitchBorder),
        )

        // Solid bottom scroll indicator pill with upward arrow
        val pillW = phoneW * 0.42f
        val pillH = phoneH * 0.085f
        val pillL = left + (phoneW - pillW) / 2f
        val pillT = top + phoneH - pillH - phoneH * 0.07f
        drawRoundRect(
            color = AccentBlue,
            topLeft = Offset(pillL, pillT),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(pillH / 2f, pillH / 2f),
        )
        val cx = pillL + pillW / 2f
        val cy = pillT + pillH / 2f
        val arrowPath = Path().apply {
            moveTo(cx - 12f, cy + 5f)
            lineTo(cx, cy - 7f)
            lineTo(cx + 12f, cy + 5f)
        }
        drawPath(arrowPath, color = PureWhite, style = Stroke(width = 4.5f, cap = StrokeCap.Round))
    }
}

/**
 * Slide 4: Drag to Delete — Left-side floating preview dragged downward into red delete target.
 */
@Composable
fun DragDeleteTutorialIllustration(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "delete_anim")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "delete_progress",
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val phoneW = size.width * 0.50f
        val phoneH = size.height * 0.86f
        val left = (size.width - phoneW) / 2f
        val top = (size.height - phoneH) / 2f

        drawPhoneFrame(left, top, phoneW, phoneH)

        val moveT = ((progress - 0.12f) / 0.58f).coerceIn(0f, 1f)
        val reachedBottom = progress >= 0.62f
        val fadeOut = if (progress > 0.82f) ((1f - progress) / 0.18f).coerceIn(0f, 1f) else 1f

        // Start: left side floating thumbnail; End: center-bottom delete target
        val thumbW = phoneW * 0.30f * (if (reachedBottom) 0.78f else 1f)
        val thumbH = phoneH * 0.24f * (if (reachedBottom) 0.78f else 1f)

        val startX = left + phoneW * 0.10f
        val startY = top + phoneH * 0.44f
        val endX = left + (phoneW - thumbW) / 2f
        val endY = top + phoneH * 0.73f - thumbH / 2f

        val curX = startX + (endX - startX) * moveT
        val curY = startY + (endY - startY) * moveT

        // Dashed path hint
        drawLine(
            color = SubtleGray,
            start = Offset(startX + phoneW * 0.15f, startY + phoneH * 0.12f),
            end = Offset(left + phoneW / 2f, top + phoneH * 0.74f),
            strokeWidth = 3f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 9f), 0f),
        )

        // Bottom Delete target circle/pill
        val targetColor = if (reachedBottom) DeleteRed else CharcoalElevated
        val targetRadius = phoneW * (if (reachedBottom) 0.135f else 0.115f)
        val targetCenter = Offset(left + phoneW / 2f, top + phoneH * 0.80f)
        drawCircle(
            color = targetColor,
            radius = targetRadius,
            center = targetCenter,
        )
        drawCircle(
            color = if (reachedBottom) PureWhite else SolidDivider,
            radius = targetRadius,
            center = targetCenter,
            style = Stroke(width = 3f),
        )

        // Crisp minimal trash icon inside delete target
        val tx = targetCenter.x
        val ty = targetCenter.y
        drawLine(PureWhite, Offset(tx - 12f, ty - 7f), Offset(tx + 12f, ty - 7f), 3.5f, StrokeCap.Round)
        drawLine(PureWhite, Offset(tx - 5f, ty - 11f), Offset(tx + 5f, ty - 11f), 3.5f, StrokeCap.Round)
        drawRoundRect(
            color = PureWhite,
            topLeft = Offset(tx - 9f, ty - 4f),
            size = Size(18f, 16f),
            cornerRadius = CornerRadius(3f, 3f),
            style = Stroke(width = 3f),
        )

        // Floating thumbnail preview card
        drawRoundRect(
            color = CharcoalSurface.copy(alpha = fadeOut),
            topLeft = Offset(curX, curY),
            size = Size(thumbW, thumbH),
            cornerRadius = CornerRadius(12f, 12f),
        )
        drawRoundRect(
            color = (if (reachedBottom) DeleteRed else AccentBlue).copy(alpha = fadeOut),
            topLeft = Offset(curX, curY),
            size = Size(thumbW, thumbH),
            cornerRadius = CornerRadius(12f, 12f),
            style = Stroke(width = 3.5f),
        )
        // Tiny blue accent bar inside preview thumbnail
        drawRoundRect(
            color = AccentBlue.copy(alpha = fadeOut),
            topLeft = Offset(curX + thumbW * 0.16f, curY + thumbH * 0.20f),
            size = Size(thumbW * 0.68f, thumbH * 0.22f),
            cornerRadius = CornerRadius(4f, 4f),
        )
        drawRoundRect(
            color = SubtleGray.copy(alpha = fadeOut),
            topLeft = Offset(curX + thumbW * 0.16f, curY + thumbH * 0.52f),
            size = Size(thumbW * 0.52f, thumbH * 0.14f),
            cornerRadius = CornerRadius(4f, 4f),
        )

        // Touch finger indicator following thumbnail during drag
        if (moveT > 0f && fadeOut > 0.2f) {
            drawCircle(
                color = PureWhite.copy(alpha = 0.85f * fadeOut),
                radius = phoneW * 0.042f,
                center = Offset(curX + thumbW * 0.5f, curY + thumbH * 0.5f),
            )
            drawCircle(
                color = (if (reachedBottom) DeleteRed else AccentBlue).copy(alpha = fadeOut),
                radius = phoneW * 0.068f,
                center = Offset(curX + thumbW * 0.5f, curY + thumbH * 0.5f),
                style = Stroke(width = 3f),
            )
        }
    }
}
