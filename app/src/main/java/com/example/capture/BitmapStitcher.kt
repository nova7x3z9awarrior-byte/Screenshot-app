package com.example.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import kotlin.math.abs

/**
 * Ultra-fast, low-CPU vertical overlap detector and seamless stitcher for scrolling screenshots.
 * Reads sampled pixel columns in bulk via row-level `getPixels()` instead of thousands of
 * per-pixel JNI `getPixel()` calls — drastically reducing CPU time, GC pressure, and battery drain.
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
        val rowW = (xEnd - xStart).coerceAtLeast(1)
        val sampleCols = 24
        val sampleRows = 32
        val xStep = (rowW / (sampleCols + 1)).coerceAtLeast(1)
        val yStep = ((yEnd - yStart) / (sampleRows + 1)).coerceAtLeast(1)

        val prevRow = IntArray(rowW)
        val nextRow = IntArray(rowW)

        var totalDiff = 0L
        var samples = 0
        var y = yStart + yStep
        while (y < yEnd) {
            previous.getPixels(prevRow, 0, rowW, xStart, y, rowW, 1)
            next.getPixels(nextRow, 0, rowW, xStart, y, rowW, 1)
            var x = xStep
            while (x < rowW) {
                totalDiff += pixelL1Diff(prevRow[x], nextRow[x])
                samples++
                x += xStep
            }
            y += yStep
        }
        if (samples == 0) return true
        return (totalDiff.toFloat() / samples.toFloat()) < 3.5f
    }

    /**
     * Finds how `next` aligns vertically with `previous` inside the safe scrollable area.
     * Bulk-reads the inner 15%..85% horizontal band once into compact `IntArray` buffers
     * so coarse + fine scans run purely in primitive JVM memory with zero JNI calls per pixel.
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

        // Inner 15%..85% avoids scrollbars and floating action buttons
        val numCols = 32
        val colStart = (w * 0.15f).toInt()
        val colWidth = (w * 0.70f).toInt().coerceAtLeast(numCols)
        val colStep = (colWidth / numCols).coerceAtLeast(1)
        val relCols = IntArray(numCols) { i -> (i * colStep).coerceAtMost(colWidth - 1) }

        val stripHeight = 44.coerceAtMost(contentHeight / 6)
        val templateRows = 8
        val templateStep = (stripHeight / templateRows).coerceAtLeast(1)

        // Downsample `next`'s entire safe vertical band into a compact flat array: 32 cols × nextH rows
        val nextBand = IntArray(nextH * numCols)
        val rowScratch = IntArray(colWidth)
        for (y in safeTop until (nextH - safeBottom)) {
            next.getPixels(rowScratch, 0, colWidth, colStart, y, colWidth, 1)
            val rowOffset = y * numCols
            for (c in 0 until numCols) {
                nextBand[rowOffset + c] = rowScratch[relCols[c]]
            }
        }

        // Select the highest-contrast candidate strip from `previous`
        val candidateFractions = floatArrayOf(0.84f, 0.72f, 0.60f, 0.48f)
        var bestTemplateY = (safeTop + (contentHeight * 0.72f).toInt())
            .coerceAtMost(prevH - safeBottom - stripHeight - 8)
        var bestVariance = -1L

        val prevBand = IntArray(templateRows * numCols)
        val candidateBand = IntArray(templateRows * numCols)

        for (fraction in candidateFractions) {
            val candY = (safeTop + (contentHeight * fraction).toInt() - stripHeight)
                .coerceIn(safeTop + 8, (prevH - safeBottom - stripHeight - 8).coerceAtLeast(safeTop + 8))
            sampleRowsFromBitmap(previous, candY, templateRows, templateStep, colStart, colWidth, relCols, rowScratch, candidateBand)
            val v = computeVariance(candidateBand)
            if (v > bestVariance) {
                bestVariance = v
                bestTemplateY = candY
                System.arraycopy(candidateBand, 0, prevBand, 0, candidateBand.size)
            }
        }

        if (bestVariance < 120L) {
            return null
        }

        val searchMinY = safeTop
        val searchMaxY = (bestTemplateY - 36).coerceAtLeast(searchMinY + 1)

        var bestY = -1
        var bestScore = Long.MAX_VALUE

        // Fast pure-array coarse scan (4px step)
        var y = searchMinY
        while (y <= searchMaxY) {
            val score = stripDiffFlat(nextBand, nextH, numCols, y, prevBand, templateRows, templateStep, bestScore)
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
            val score = stripDiffFlat(nextBand, nextH, numCols, ry, prevBand, templateRows, templateStep, bestScore)
            if (score < bestScore) {
                bestScore = score
                bestY = ry
            }
        }

        val avgDiff = bestScore.toFloat() / (templateRows * numCols).toFloat()
        if (avgDiff > 18f) {
            return null
        }

        val shiftPx = bestTemplateY - bestY
        if (shiftPx < 44) return null

        // Secondary verification strip 40px away to reject repeated dividers/sticky headers
        val verifyOffset = if (bestTemplateY - 40 >= safeTop + 8 && bestY - 40 >= safeTop) -40 else 40
        val prevVerifyY = bestTemplateY + verifyOffset
        val nextVerifyY = bestY + verifyOffset
        if (prevVerifyY in safeTop until (prevH - safeBottom - stripHeight) &&
            nextVerifyY in safeTop until (nextH - safeBottom - stripHeight)
        ) {
            val verifyRows = 4
            val verifyTemplate = IntArray(verifyRows * numCols)
            sampleRowsFromBitmap(previous, prevVerifyY, verifyRows, templateStep * 2, colStart, colWidth, relCols, rowScratch, verifyTemplate)
            val verifyScore = stripDiffFlat(nextBand, nextH, numCols, nextVerifyY, verifyTemplate, verifyRows, templateStep * 2, Long.MAX_VALUE)
            val verifyAvg = verifyScore.toFloat() / (verifyRows * numCols).toFloat()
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
     * Stitches accumulated `base` with `next` cleanly at the matched seam using single-frame -> base offset mapping.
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
            canvas.drawBitmap(
                base,
                Rect(0, 0, targetWidth, baseSeamY),
                Rect(0, 0, targetWidth, baseSeamY),
                null,
            )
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

    private fun sampleRowsFromBitmap(
        bitmap: Bitmap,
        startY: Int,
        rows: Int,
        stepY: Int,
        colStart: Int,
        colWidth: Int,
        relCols: IntArray,
        rowScratch: IntArray,
        out: IntArray,
    ) {
        val h = bitmap.height
        val numCols = relCols.size
        for (r in 0 until rows) {
            val y = (startY + r * stepY).coerceAtMost(h - 1)
            bitmap.getPixels(rowScratch, 0, colWidth, colStart, y, colWidth, 1)
            val rowOffset = r * numCols
            for (c in 0 until numCols) {
                out[rowOffset + c] = rowScratch[relCols[c]]
            }
        }
    }

    private fun computeVariance(pixels: IntArray): Long {
        val count = pixels.size
        if (count == 0) return 0L
        var sum = 0L
        var sumSq = 0L
        for (i in 0 until count) {
            val p = pixels[i]
            val luma = (((p shr 16) and 0xFF) * 3 + ((p shr 8) and 0xFF) * 6 + (p and 0xFF)) / 10
            sum += luma
            sumSq += luma * luma
        }
        val mean = sum / count
        return (sumSq / count) - (mean * mean)
    }

    /**
     * Pure flat-array diff with early abort whenever running sum already exceeds `abortAbove`.
     */
    private fun stripDiffFlat(
        nextBand: IntArray,
        nextH: Int,
        numCols: Int,
        startY: Int,
        template: IntArray,
        rows: Int,
        stepY: Int,
        abortAbove: Long,
    ): Long {
        var sum = 0L
        val maxY = nextH - 1
        for (r in 0 until rows) {
            val y = (startY + r * stepY).coerceAtMost(maxY)
            val nextOff = y * numCols
            val tplOff = r * numCols
            for (c in 0 until numCols) {
                sum += pixelL1Diff(template[tplOff + c], nextBand[nextOff + c])
            }
            if (sum >= abortAbove) return sum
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
