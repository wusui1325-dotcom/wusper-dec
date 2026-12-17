package com.wusper.dec.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Base64
import com.wusper.dec.model.CoarseRegion
import java.io.ByteArrayOutputStream
import kotlin.math.min

object GridOverlayRenderer {

    fun drawCoarseRegionOverlay(source: Bitmap): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val w = out.width.toFloat()
        val h = out.height.toFloat()

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 255, 255, 255)
            strokeWidth = (min(w, h) * 0.004f).coerceAtLeast(2f)
            style = Paint.Style.STROKE
        }
        val shadowLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 11, 11, 12)
            strokeWidth = linePaint.strokeWidth + 2f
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
            color = Color.argb(200, 11, 11, 12)
            style = Paint.Style.FILL
        }
        val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (min(w, h) * 0.032f).coerceIn(22f, 44f)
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
        for ((text, pos) in labels) {
            val tw = labelText.measureText(text)
            val padX = 14f
            val padY = 10f
            val fm = labelText.fontMetrics
            val th = fm.descent - fm.ascent
            canvas.drawRoundRect(
                pos.first - tw / 2f - padX,
                pos.second - th / 2f - padY,
                pos.first + tw / 2f + padX,
                pos.second + th / 2f + padY,
                10f,
                10f,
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

    fun drawFineGridOverlay(
        cropped: Bitmap,
        cols: Int,
        rows: Int,
        startIndex: Int = 1,
    ): Bitmap {
        // Upscale if crop is small so cell numbers remain razor-sharp for vision model
        val minTarget = 960
        val scale = if (min(cropped.width, cropped.height) < minTarget) {
            (minTarget.toFloat() / min(cropped.width, cropped.height).toFloat()).coerceAtMost(2.5f)
        } else {
            1f
        }
        val outW = (cropped.width * scale).toInt().coerceAtLeast(cols * 28)
        val outH = (cropped.height * scale).toInt().coerceAtLeast(rows * 28)
        val out = Bitmap.createScaledBitmap(cropped, outW, outH, true)
            .copy(Bitmap.Config.ARGB_8888, true)

        val canvas = Canvas(out)
        val cellW = outW.toFloat() / cols.toFloat()
        val cellH = outH.toFloat() / rows.toFloat()

        val darkLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(150, 11, 11, 12)
            strokeWidth = 2.2f
        }
        val lightLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(150, 255, 255, 255)
            strokeWidth = 1.0f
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

        val textSizePx = (min(cellW, cellH) * 0.36f).coerceIn(11f, 34f)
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
                val halfBgW = (tw * 0.5f + 4f).coerceAtMost(cellW * 0.45f)
                val halfBgH = (textSizePx * 0.62f).coerceAtMost(cellH * 0.40f)
                canvas.drawRoundRect(
                    cx - halfBgW,
                    cy - halfBgH,
                    cx + halfBgW,
                    cy + halfBgH,
                    4f,
                    4f,
                    pillPaint,
                )
                canvas.drawText(label, cx, cy + baselineOffset, textPaint)
                idx++
            }
        }
        return out
    }

    fun encodeJpegBase64(bitmap: Bitmap, maxDimPx: Int, quality: Int = 82): String {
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
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    fun coarseRegionDescriptionMap(): LinkedHashMap<String, String> = linkedMapOf(
        CoarseRegion.TOP_LEFT.id to "Target element is inside the TOP_LEFT region (upper-left quadrant).",
        CoarseRegion.TOP_RIGHT.id to "Target element is inside the TOP_RIGHT region (upper-right quadrant).",
        CoarseRegion.BOTTOM_LEFT.id to "Target element is inside the BOTTOM_LEFT region (lower-left quadrant).",
        CoarseRegion.BOTTOM_RIGHT.id to "Target element is inside the BOTTOM_RIGHT region (lower-right quadrant).",
        CoarseRegion.CENTER.id to "Target element is inside the CENTER region (middle area of the screen).",
    )
}
