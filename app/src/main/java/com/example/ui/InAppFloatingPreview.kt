package com.example.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ScreenshotsApp
import com.example.capture.CaptureStore
import com.example.capture.InAppPreviewData
import com.example.capture.MediaStoreHelper
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.DeleteRed
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SolidDivider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * In-app Compose mirror of the left-side floating screenshot preview & drag-to-delete target.
 * Includes crisp slide-in/slide-out animations, smooth spring snap-back, and accurate first-frame hit detection.
 */
@Composable
fun InAppFloatingPreviewHost(
    preview: InAppPreviewData?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val offsetX = remember(preview?.id) { Animatable(0f) }
    val offsetY = remember(preview?.id) { Animatable(0f) }
    var isDragging by remember(preview?.id) { mutableStateOf(false) }
    var isOverDelete by remember(preview?.id) { mutableStateOf(false) }
    var deleteCenterX by remember { mutableFloatStateOf(0f) }
    var deleteCenterY by remember { mutableFloatStateOf(0f) }
    var rootWidth by remember { mutableFloatStateOf(0f) }
    var rootHeight by remember { mutableFloatStateOf(0f) }
    var previewOriginX by remember { mutableFloatStateOf(0f) }
    var previewOriginY by remember { mutableFloatStateOf(0f) }
    var previewW by remember { mutableFloatStateOf(0f) }
    var previewH by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(preview?.id, isDragging) {
        if (preview != null && !isDragging) {
            delay(preview.durationMs)
            CaptureStore.clearInAppPreview()
        }
    }

    val deleteScale by animateFloatAsState(
        targetValue = if (isOverDelete) 1.15f else 1f,
        animationSpec = spring(stiffness = 450f),
        label = "delete_target_scale",
    )
    val previewScale by animateFloatAsState(
        targetValue = when {
            isOverDelete -> 0.72f
            isDragging -> 0.92f
            else -> 1f
        },
        animationSpec = spring(stiffness = 500f),
        label = "preview_scale",
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    rootWidth = coords.size.width.toFloat()
                    rootHeight = coords.size.height.toFloat()
                },
        ) {
            // Left-side compact floating thumbnail with slide-in / slide-out animation
            AnimatedVisibility(
                visible = preview != null,
                enter = slideInHorizontally(animationSpec = tween(220)) { -it - 48 } + fadeIn(tween(180)),
                exit = slideOutHorizontally(animationSpec = tween(200)) { -it - 48 } + fadeOut(tween(160)),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 14.dp, bottom = 92.dp),
            ) {
                val activePreview = preview ?: return@AnimatedVisibility
                val thumbnailBitmap = remember(activePreview.thumbnail) {
                    activePreview.thumbnail.asImageBitmap()
                }

                Box(
                    modifier = Modifier
                        .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
                        .scale(previewScale)
                        .onGloballyPositioned { coords ->
                            previewOriginX = coords.positionInRoot().x
                            previewOriginY = coords.positionInRoot().y
                            previewW = coords.size.width.toFloat()
                            previewH = coords.size.height.toFloat()
                        }
                        .width(102.dp)
                        .height(172.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CharcoalSurface)
                        .border(1.dp, SolidDivider, RoundedCornerShape(14.dp))
                        .padding(4.dp)
                        .clickable(enabled = !isDragging) {
                            val shot = activePreview.screenshot
                            val deferred = activePreview.saveDeferred
                            CaptureStore.clearInAppPreview()
                            if (shot != null) {
                                MediaStoreHelper.openInDefaultGallery(context, shot)
                            } else if (deferred != null) {
                                scope.launch {
                                    val resolved = deferred.await()
                                    if (resolved != null) {
                                        MediaStoreHelper.openInDefaultGallery(context, resolved)
                                    } else {
                                        Toast.makeText(context, R.string.msg_capture_failed, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                        .pointerInput(activePreview.id) {
                            detectDragGestures(
                                onDragStart = {
                                    isDragging = true
                                    isOverDelete = false
                                },
                                onDragEnd = {
                                    if (isOverDelete) {
                                        val shot = activePreview.screenshot
                                        val deferred = activePreview.saveDeferred
                                        ScreenshotsApp.instance.feedbackHelper.vibrateDelete(activePreview.hapticEnabled)
                                        CaptureStore.clearInAppPreview()
                                        scope.launch {
                                            val resolved = shot ?: deferred?.await()
                                            val ok = resolved != null && MediaStoreHelper.deleteScreenshot(context, resolved)
                                            val msg = if (ok) R.string.msg_deleted else R.string.msg_delete_failed
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        isDragging = false
                                        isOverDelete = false
                                        scope.launch {
                                            launch { offsetX.animateTo(0f, spring(stiffness = 450f)) }
                                            launch { offsetY.animateTo(0f, spring(stiffness = 450f)) }
                                        }
                                    }
                                },
                                onDragCancel = {
                                    isDragging = false
                                    isOverDelete = false
                                    scope.launch {
                                        launch { offsetX.animateTo(0f, spring(stiffness = 450f)) }
                                        launch { offsetY.animateTo(0f, spring(stiffness = 450f)) }
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val newX = offsetX.value + dragAmount.x
                                    val newY = offsetY.value + dragAmount.y
                                    scope.launch {
                                        offsetX.snapTo(newX)
                                        offsetY.snapTo(newY)
                                    }
                                    val targetCx = if (deleteCenterY > 0f) deleteCenterX else rootWidth / 2f
                                    val targetCy = if (deleteCenterY > 0f) deleteCenterY else rootHeight - 72.dp.toPx()
                                    val curCx = previewOriginX + previewW / 2f
                                    val curCy = previewOriginY + previewH / 2f
                                    val dx = curCx - targetCx
                                    val dy = curCy - targetCy
                                    val radius = 110.dp.toPx()
                                    val hitNow = rootHeight > 0f && (dx * dx + dy * dy) <= (radius * radius)
                                    if (hitNow && !isOverDelete) {
                                        ScreenshotsApp.instance.feedbackHelper.vibrateTick(activePreview.hapticEnabled)
                                    }
                                    isOverDelete = hitNow
                                },
                            )
                        }
                        .testTag("in_app_floating_preview"),
                ) {
                    Image(
                        bitmap = thumbnailBitmap,
                        contentDescription = stringResource(R.string.cd_preview_thumbnail),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(AmoledBlack),
                    )
                }
            }

            // Bottom Drag-to-Delete target
            AnimatedVisibility(
                visible = preview != null && isDragging,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 36.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .scale(deleteScale)
                        .onGloballyPositioned { coords ->
                            deleteCenterX = coords.positionInRoot().x + coords.size.width / 2f
                            deleteCenterY = coords.positionInRoot().y + coords.size.height / 2f
                        }
                        .clip(RoundedCornerShape(28.dp))
                        .background(if (isOverDelete) DeleteRed else CharcoalSurface)
                        .border(
                            width = 1.dp,
                            color = if (isOverDelete) PureWhite else SolidDivider,
                            shape = RoundedCornerShape(28.dp),
                        )
                        .padding(horizontal = 26.dp, vertical = 12.dp)
                        .testTag("in_app_delete_target"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.cd_delete_icon),
                        tint = PureWhite,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = stringResource(R.string.delete_target_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = PureWhite,
                    )
                }
            }
        }
    }
}
