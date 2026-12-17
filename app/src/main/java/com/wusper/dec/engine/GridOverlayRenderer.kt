package com.wusper.dec.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.util.Base64
import com.wusper.dec.model.CoarseRegion
import java.io.ByteArrayOutputStream
import kotlin.math.min

object GridOverlayRenderer {

    /**
     * Scales down BEFORE drawing the 5-region overlay to avoid allocating and painting
     * full tablet-resolution (e.g. 2560x1600) bitmaps on CPU.
     */
    fun drawCoarseRegionOverlay(source: Bitmap, maxDimPx: Int = 720): Bitmap {
        val maxSide = maxOf(source.width, source.height)
        val scale = if (maxSide > maxDimPx) maxDimPx.toFloat() / maxSide.toFloat() else 1f
        val outW = (source.width * scale).toInt().coerceAtLeast(1)
        val outH = (source.height * scale).toInt().coerceAtLeast(1)

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val srcRect = Rect(0, 0, source.width, source.height)
        val dstRect = Rect(0, 0, outW, outH)
        canvas.drawBitmap(source, srcRect, dstRect, Paint(Paint.FILTER_BITMAP_FLAG))

        val w = outW.toFloat()
        val h = outH.toFloat()

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 255, 255, 255)
            strokeWidth = (min(w, h) * 0.004f).coerceAtLeast(1.8f)
            style = Paint.Style.STROKE
        }
        val shadowLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 11, 11, 12)
            strokeWidth = linePaint.strokeWidth + 1.8f
            style = Paint.Style.STROKE
        }

        // Crosshairs + center box
        canvas.drawLine(w * 0.5f, 0f, w * 0.5f, h, shadowLinePaint)
        canvas.drawLine(0f, h * 0.5f, w, h * 0.5f, shadowLinePaint)
        canvas.drawLine(w * 0.5f, 0f, w * 0.5f, h, linePaint)
        canvas.drawLine(0f, h * 0.5f, w, h * 0.5f, linePaint)

        canvas.drawRect(w * 0.225f, h * 0.225f, w * 0.775f, h * 0.775f, shadowLinePaint)
        canvas.drawRect(w * 0.225f, h * 0.225f, w * 0.775f, h * 0.775f, linePaint)

        val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(195, 11, 11, 12)
            style = Paint.Style.FILL
        }
        val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (min(w, h) * 0.032f).coerceIn(14f, 28f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        val labels = listOf(
            "TOP_LEFT" to (w * 0.22f to h * 0.14f),
            "TOP_RIGHT" to (w * 0.78f to h * 0.14f),
            "CENTER" to (w * 0.50f to h * 0.50f),
            "BOTTOM_LEFT" to (w * 0.22f to h * 0.86f),
            "BOTTOM_RIGHT" to (w * 0.78f to h * 0.86f),
        )
        val fm = labelText.fontMetrics
        val th = fm.descent - fm.ascent
        for ((text, pos) in labels) {
            val tw = labelText.measureText(text)
            val padX = 8f
            val padY = 5f
            canvas.drawRoundRect(
                pos.first - tw / 2f - padX,
                pos.second - th / 2f - padY,
                pos.first + tw / 2f + padX,
                pos.second + th / 2f + padY,
                7f,
                7f,
                labelBg,
            )
            canvas.drawText(text, pos.first, pos.second - (fm.ascent + fm.descent) / 2f, labelText)
        }
        return out
    }

    fun cropRegion(source: Bitmap, rect: PixelRect): Bitmap {
        val safeLeft = rect.left.coerceIn(0, (source.width - 1).coerceAtLeast(0))
        val safeTop = rect.top.coerceIn(0, (source.height - 1).coerceAtLeast(0))
        val safeW = rect.width.coerceAtMost(source.width - safeLeft).coerceAtLeast(1)
        val safeH = rect.height.coerceAtMost(source.height - safeTop).coerceAtLeast(1)
        return Bitmap.createBitmap(source, safeLeft, safeTop, safeW, safeH)
    }

    /**
     * Draws fine grid directly onto a single target-sized mutable bitmap (no double copy,
     * no upscaling beyond maxDimPx).
     */
    fun drawFineGridOverlay(
        cropped: Bitmap,
        cols: Int,
        rows: Int,
        startIndex: Int = 1,
        maxDimPx: Int = 840,
    ): Bitmap {
        val maxSide = maxOf(cropped.width, cropped.height)
        val minGridSide = maxOf(cols * 26, rows * 26)
        val targetMax = maxDimPx.coerceAtLeast(minGridSide)
        val scale = when {
            maxSide > targetMax -> targetMax.toFloat() / maxSide.toFloat()
            maxSide < minGridSide -> (minGridSide.toFloat() / maxSide.toFloat()).coerceAtMost(2.0f)
            else -> 1f
        }
        val outW = (cropped.width * scale).toInt().coerceAtLeast(cols * 24)
        val outH = (cropped.height * scale).toInt().coerceAtLeast(rows * 24)

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(
            cropped,
            Rect(0, 0, cropped.width, cropped.height),
            Rect(0, 0, outW, outH),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )

        val cellW = outW.toFloat() / cols.toFloat()
        val cellH = outH.toFloat() / rows.toFloat()

        val darkLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(145, 11, 11, 12)
            strokeWidth = 1.8f
        }
        val lightLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(145, 255, 255, 255)
            strokeWidth = 0.9f
        }

        for (c in 1 until cols) {
            val x = c * cellW
            canvas.drawLine(x, 0f, x, outH.toFloat(), darkLine)
            canvas.drawLine(x, 0f, x, outH.toFloat(), lightLine)
        }
        for (r in 1 until rows) {
            val y = r * cellH
            canvas.drawLine(0f, y, outW.toFloat(), y, darkLine)
            canvas.drawLine(0f, y, outW.toFloat(), y, lightLine)
        }

        val textSizePx = (min(cellW, cellH) * 0.36f).coerceIn(10f, 28f)
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 11, 11, 12)
            style = Paint.Style.FILL
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = textSizePx
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = textPaint.fontMetrics
        val baselineOffset = -(fm.ascent + fm.descent) / 2f

        var idx = startIndex
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val cx = (c + 0.5f) * cellW
                val cy = (r + 0.5f) * cellH
                val label = idx.toString()
                val tw = textPaint.measureText(label)
                val halfBgW = (tw * 0.5f + 3f).coerceAtMost(cellW * 0.45f)
                val halfBgH = (textSizePx * 0.60f).coerceAtMost(cellH * 0.40f)
                canvas.drawRoundRect(
                    cx - halfBgW,
                    cy - halfBgH,
                    cx + halfBgW,
                    cy + halfBgH,
                    3.5f,
                    3.5f,
                    pillPaint,
                )
                canvas.drawText(label, cx, cy + baselineOffset, textPaint)
                idx++
            }
        }
        return out
    }

    fun encodeJpegBase64(bitmap: Bitmap, maxDimPx: Int, quality: Int = 68): String {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        val scaled = if (maxSide > maxDimPx) {
            val ratio = maxDimPx.toFloat() / maxSide.toFloat()
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            bitmap
        }
        val baos = ByteArrayOutputStream(32 * 1024)
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    fun coarseRegionDescriptionMap(): LinkedHashMap<String, String> = linkedMapOf(
        CoarseRegion.TOP_LEFT.id to "TOP_LEFT quadrant",
        CoarseRegion.TOP_RIGHT.id to "TOP_RIGHT quadrant",
        CoarseRegion.BOTTOM_LEFT.id to "BOTTOM_LEFT quadrant",
        CoarseRegion.BOTTOM_RIGHT.id to "BOTTOM_RIGHT quadrant",
        CoarseRegion.CENTER.id to "CENTER area",
    )
}
