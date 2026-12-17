package com.wusper.dec.engine

import com.wusper.dec.model.CoarseRegion
import kotlin.math.roundToInt

data class PixelRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(1)
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

data class ScreenPoint(
    val x: Float,
    val y: Float,
)

object GridMath {
    fun coarseRegionRect(region: CoarseRegion, screenWidth: Int, screenHeight: Int): PixelRect {
        val w = screenWidth.coerceAtLeast(1)
        val h = screenHeight.coerceAtLeast(1)
        val left = (region.leftFrac * w).roundToInt().coerceIn(0, w - 1)
        val top = (region.topFrac * h).roundToInt().coerceIn(0, h - 1)
        val right = (region.rightFrac * w).roundToInt().coerceIn(left + 1, w)
        val bottom = (region.bottomFrac * h).roundToInt().coerceIn(top + 1, h)
        return PixelRect(left, top, right, bottom)
    }

    fun formatCellId(index1Based: Int): String = "c%03d".format(index1Based)

    fun parseCellIndex(cellId: String?): Int? {
        if (cellId.isNullOrBlank()) return null
        val digits = cellId.filter { it.isDigit() }
        return digits.toIntOrNull()
    }

    fun cellCenterInRect(
        cellIndex1Based: Int,
        cols: Int,
        rows: Int,
        rect: PixelRect,
    ): ScreenPoint {
        val total = (cols * rows).coerceAtLeast(1)
        val clamped = cellIndex1Based.coerceIn(1, total) - 1
        val row = clamped / cols
        val col = clamped % cols
        val cellW = rect.width.toFloat() / cols.toFloat()
        val cellH = rect.height.toFloat() / rows.toFloat()
        val x = rect.left + (col + 0.5f) * cellW
        val y = rect.top + (row + 0.5f) * cellH
        return ScreenPoint(x, y)
    }

    fun microZoomRectAround(
        center: ScreenPoint,
        cropRect: PixelRect,
        cols: Int,
        rows: Int,
        screenWidth: Int,
        screenHeight: Int,
    ): PixelRect {
        val cellW = cropRect.width.toFloat() / cols.toFloat()
        val cellH = cropRect.height.toFloat() / rows.toFloat()
        val halfW = (cellW * 1.8f).coerceAtLeast(64f)
        val halfH = (cellH * 1.8f).coerceAtLeast(64f)
        val left = (center.x - halfW).roundToInt().coerceIn(0, (screenWidth - 2).coerceAtLeast(0))
        val top = (center.y - halfH).roundToInt().coerceIn(0, (screenHeight - 2).coerceAtLeast(0))
        val right = (center.x + halfW).roundToInt().coerceIn(left + 2, screenWidth.coerceAtLeast(left + 2))
        val bottom = (center.y + halfH).roundToInt().coerceIn(top + 2, screenHeight.coerceAtLeast(top + 2))
        return PixelRect(left, top, right, bottom)
    }
}
