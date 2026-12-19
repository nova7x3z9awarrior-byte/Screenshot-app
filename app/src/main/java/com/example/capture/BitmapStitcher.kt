package com.example.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import kotlin.math.abs

/**
 * Lightweight vertical overlap detector and seamless stitcher for scrolling screenshots.
 * Fixes multi-section seam coordinate mapping, selects the highest-texture strip to avoid
 * sticky headers/FABs/solid backgrounds, and enforces memory limits safely.
 */
object BitmapStitcher {

    const val MAX_STITCHED_HEIGHT_PX = 12_000
    const val MAX_SECTIONS = 14

    /**
     * Checks whether two frames are effectively identical (bottom reached or app doesn't scroll).
     */
    fun framesAreEffectivelyEqual(
        previous: Bitmap,
        next: Bitmap,
        topIgnorePx: Int,
        bottomIgnorePx: Int,
    ): Boolean {
        if (previous.width != next.width || previous.height != next.height) return false
        val w = previous.width
        val h = previous.height
        val yStart = topIgnorePx.coerceIn(0, h / 3)
        val yEnd = (h - bottomIgnorePx).coerceIn(yStart + 1, h)
        val xStart = (w * 0.14f).toInt()
        val xEnd = (w * 0.86f).toInt()
        val sampleCols = 24
        val sampleRows = 32
        val xStep = ((xEnd - xStart) / (sampleCols + 1)).coerceAtLeast(1)
        val yStep = ((yEnd - yStart) / (sampleRows + 1)).coerceAtLeast(1)

        var totalDiff = 0L
        var samples = 0
        var y = yStart + yStep
        while (y < yEnd) {
            var x = xStart + xStep
            while (x < xEnd) {
                totalDiff += pixelL1Diff(previous.getPixel(x, y), next.getPixel(x, y))
                samples++
                x += xStep
            }
            y += yStep
        }
        if (samples == 0) return true
        val avgDiff = totalDiff.toFloat() / samples.toFloat()
        return avgDiff < 3.5f
    }

    /**
     * Finds how `next` aligns vertically with `previous` inside the safe scrollable area.
     * `seamPrevY` is returned in `previous` (single-frame) coordinates.
     * `stitch()` maps it accurately into accumulated `base` coordinates!
     */
    fun findNewContentOffset(
        previous: Bitmap,
        next: Bitmap,
        topIgnorePx: Int,
        bottomIgnorePx: Int,
    ): OverlapResult? {
        val w = minOf(previous.width, next.width)
        val prevH = previous.height
        val nextH = next.height
        if (w < 80 || prevH < 240 || nextH < 240) return null

        val safeTop = topIgnorePx.coerceIn(0, nextH / 3)
        val safeBottom = bottomIgnorePx.coerceIn(0, nextH / 3)
        val contentHeight = nextH - safeTop - safeBottom
        if (contentHeight < 140) return null

        // Focus strictly on inner 15%..85% horizontally to avoid scrollbars and floating FABs
        val numCols = 32
        val colStart = (w * 0.15f).toInt()
        val colWidth = (w * 0.70f).toInt().coerceAtLeast(numCols)
        val colStep = (colWidth / numCols).coerceAtLeast(1)
        val cols = IntArray(numCols) { i -> (colStart + i * colStep).coerceAtMost(w - 1) }

        val stripHeight = 44.coerceAtMost(contentHeight / 6)
        val templateRows = 8
        val templateStep = (stripHeight / templateRows).coerceAtLeast(1)

        // Pick the candidate strip with the highest luminance contrast (avoids flat dark/white areas)
        val candidateFractions = floatArrayOf(0.84f, 0.72f, 0.60f, 0.48f)
        var bestTemplateY = (safeTop + (contentHeight * 0.72f).toInt()).coerceAtMost(prevH - safeBottom - stripHeight - 8)
        var bestVariance = -1L

        for (fraction in candidateFractions) {
            val candY = (safeTop + (contentHeight * fraction).toInt() - stripHeight)
                .coerceIn(safeTop + 8, (prevH - safeBottom - stripHeight - 8).coerceAtLeast(safeTop + 8))
            val v = computeStripVariance(previous, candY, cols, templateRows, templateStep)
            if (v > bestVariance) {
                bestVariance = v
                bestTemplateY = candY
            }
        }

        // If every candidate strip is completely flat/uniform, overlap cannot be trusted
        if (bestVariance < 120L) {
            return null
        }

        val template = Array(templateRows) { r ->
            val y = (bestTemplateY + r * templateStep).coerceAtMost(prevH - 1)
            IntArray(numCols) { c -> previous.getPixel(cols[c], y) }
        }

        val searchMinY = safeTop
        val searchMaxY = (bestTemplateY - 36).coerceAtLeast(searchMinY + 1)

        var bestY = -1
        var bestScore = Long.MAX_VALUE

        // Coarse scan (4px step)
        var y = searchMinY
        while (y <= searchMaxY) {
            val score = stripDiff(next, y, template, cols, templateStep)
            if (score < bestScore) {
                bestScore = score
                bestY = y
            }
            y += 4
        }
        if (bestY < 0) return null

        // Fine scan (+/- 6px, 1px step)
        val refineMin = (bestY - 6).coerceAtLeast(searchMinY)
        val refineMax = (bestY + 6).coerceAtMost(searchMaxY)
        for (ry in refineMin..refineMax) {
            val score = stripDiff(next, ry, template, cols, templateStep)
            if (score < bestScore) {
                bestScore = score
                bestY = ry
            }
        }

        val totalSamples = templateRows * numCols
        val avgDiff = bestScore.toFloat() / totalSamples.toFloat()
        if (avgDiff > 18f) {
            return null
        }

        val shiftPx = bestTemplateY - bestY
        if (shiftPx < 44) return null

        // Secondary verification strip 28px above or below (prevents matching repeated divider lines/headers)
        val verifyOffset = if (bestTemplateY - 40 >= safeTop + 8 && bestY - 40 >= safeTop) -40 else 40
        val prevVerifyY = bestTemplateY + verifyOffset
        val nextVerifyY = bestY + verifyOffset
        if (prevVerifyY in safeTop until (prevH - safeBottom - stripHeight) &&
            nextVerifyY in safeTop until (nextH - safeBottom - stripHeight)
        ) {
            val verifyTemplate = Array(4) { r ->
                val vy = (prevVerifyY + r * templateStep * 2).coerceAtMost(prevH - 1)
                IntArray(numCols) { c -> previous.getPixel(cols[c], vy) }
            }
            val verifyScore = stripDiff(next, nextVerifyY, verifyTemplate, cols, templateStep * 2)
            val verifyAvg = verifyScore.toFloat() / (4f * numCols)
            if (verifyAvg > 28f) {
                return null
            }
        }

        val seamPrevY = bestTemplateY + stripHeight / 2
        val seamNextY = bestY + stripHeight / 2
        val newContentBottomY = nextH - safeBottom
        val appendedHeight = newContentBottomY - seamNextY
        if (appendedHeight < 44) return null

        return OverlapResult(
            seamPrevY = seamPrevY,
            seamNextY = seamNextY,
            nextContentBottomY = newContentBottomY,
            newHeightPx = appendedHeight,
        )
    }

    /**
     * Stitches accumulated `base` with `next` cleanly at the matched seam.
     *
     * CRITICAL FIX: `overlap.seamPrevY` is in `prevFrame` coordinates. Because intermediate
     * frames stop at `nextContentBottomY` (excluding bottom system bars), we convert to
     * accumulated `base` coordinates using `(base.height - prevFrameContentBottomY) + overlap.seamPrevY`.
     * This keeps stitching pixel-accurate across page 3, 4, 5, and beyond.
     */
    fun stitch(
        base: Bitmap,
        prevFrameContentBottomY: Int,
        next: Bitmap,
        overlap: OverlapResult,
    ): Bitmap? {
        val targetWidth = base.width
        val baseOffsetY = (base.height - prevFrameContentBottomY).coerceAtLeast(0)
        val baseSeamY = (baseOffsetY + overlap.seamPrevY).coerceIn(1, base.height)
        val rawTargetHeight = baseSeamY + overlap.newHeightPx
        val targetHeight = rawTargetHeight.coerceAtMost(MAX_STITCHED_HEIGHT_PX)
        if (targetHeight <= baseSeamY) return base

        val drawHeight = (targetHeight - baseSeamY)
            .coerceAtMost(next.height - overlap.seamNextY)
            .coerceAtLeast(1)
        val finalHeight = baseSeamY + drawHeight
        val drawWidth = minOf(targetWidth, next.width)

        return try {
            val combined = Bitmap.createBitmap(targetWidth, finalHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(combined)
            // Upper accumulated canvas right up to the seam
            canvas.drawBitmap(
                base,
                Rect(0, 0, targetWidth, baseSeamY),
                Rect(0, 0, targetWidth, baseSeamY),
                null,
            )
            // Newly revealed strip from `next` starting right at the matched seam
            canvas.drawBitmap(
                next,
                Rect(0, overlap.seamNextY, drawWidth, overlap.seamNextY + drawHeight),
                Rect(0, baseSeamY, drawWidth, finalHeight),
                null,
            )
            combined
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /**
     * Appends the bottom navigation/inset area once at the very end when scrolling completes.
     */
    fun appendFinalFooter(
        stitched: Bitmap,
        lastFrame: Bitmap,
        bottomIgnorePx: Int,
    ): Bitmap {
        val safeFooter = bottomIgnorePx.coerceIn(0, lastFrame.height / 5)
        if (safeFooter <= 0 || stitched.height + safeFooter > MAX_STITCHED_HEIGHT_PX) {
            return stitched
        }
        return try {
            val result = Bitmap.createBitmap(
                stitched.width,
                stitched.height + safeFooter,
                Bitmap.Config.ARGB_8888,
            )
            val canvas = Canvas(result)
            val drawWidth = minOf(stitched.width, lastFrame.width)
            canvas.drawBitmap(stitched, 0f, 0f, null)
            canvas.drawBitmap(
                lastFrame,
                Rect(0, lastFrame.height - safeFooter, drawWidth, lastFrame.height),
                Rect(0, stitched.height, drawWidth, result.height),
                null,
            )
            result
        } catch (_: OutOfMemoryError) {
            stitched
        }
    }

    private fun computeStripVariance(
        bitmap: Bitmap,
        startY: Int,
        cols: IntArray,
        rows: Int,
        stepY: Int,
    ): Long {
        val h = bitmap.height
        var sum = 0L
        var sumSq = 0L
        var count = 0
        for (r in 0 until rows) {
            val y = (startY + r * stepY).coerceAtMost(h - 1)
            for (c in cols.indices) {
                val p = bitmap.getPixel(cols[c], y)
                val luma = (((p shr 16) and 0xFF) * 3 + ((p shr 8) and 0xFF) * 6 + (p and 0xFF)) / 10
                sum += luma
                sumSq += luma * luma
                count++
            }
        }
        if (count == 0) return 0L
        val mean = sum / count
        return (sumSq / count) - (mean * mean)
    }

    private fun stripDiff(
        bitmap: Bitmap,
        startY: Int,
        template: Array<IntArray>,
        cols: IntArray,
        stepY: Int,
    ): Long {
        var sum = 0L
        val h = bitmap.height
        for (r in template.indices) {
            val y = (startY + r * stepY).coerceAtMost(h - 1)
            val row = template[r]
            for (c in cols.indices) {
                sum += pixelL1Diff(row[c], bitmap.getPixel(cols[c], y))
            }
        }
        return sum
    }

    private fun pixelL1Diff(p1: Int, p2: Int): Int {
        val dr = abs(((p1 shr 16) and 0xFF) - ((p2 shr 16) and 0xFF))
        val dg = abs(((p1 shr 8) and 0xFF) - ((p2 shr 8) and 0xFF))
        val db = abs((p1 and 0xFF) - (p2 and 0xFF))
        return dr + dg + db
    }

    data class OverlapResult(
        val seamPrevY: Int,
        val seamNextY: Int,
        val nextContentBottomY: Int,
        val newHeightPx: Int,
    )
}
