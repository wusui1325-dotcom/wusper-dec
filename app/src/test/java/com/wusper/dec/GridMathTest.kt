package com.wusper.dec

import com.wusper.dec.engine.GridMath
import com.wusper.dec.engine.TaskTextExtractor
import com.wusper.dec.model.ActionType
import com.wusper.dec.model.CoarseRegion
import com.wusper.dec.model.GridMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridMathTest {

    @Test
    fun coarseRegionsCoverScreenWithOverlap() {
        val w = 1080
        val h = 2400
        val tl = GridMath.coarseRegionRect(CoarseRegion.TOP_LEFT, w, h)
        val br = GridMath.coarseRegionRect(CoarseRegion.BOTTOM_RIGHT, w, h)
        val center = GridMath.coarseRegionRect(CoarseRegion.CENTER, w, h)

        assertEquals(0, tl.left)
        assertEquals(0, tl.top)
        assertTrue(tl.right > w / 2)
        assertEquals(w, br.right)
        assertEquals(h, br.bottom)
        assertTrue(center.left < w / 2 && center.right > w / 2)
    }

    @Test
    fun grid255And256CellMappingStaysWithinCropBounds() {
        val rect = GridMath.coarseRegionRect(CoarseRegion.BOTTOM_RIGHT, 1080, 2400)
        assertEquals(255, GridMode.GRID_255.totalCells)
        assertEquals(256, GridMode.GRID_256.totalCells)

        val first = GridMath.cellCenterInRect(1, 15, 17, rect)
        val last = GridMath.cellCenterInRect(255, 15, 17, rect)
        assertTrue(first.x > rect.left && first.x < rect.right)
        assertTrue(first.y > rect.top && first.y < rect.bottom)
        assertTrue(last.x > first.x && last.y > first.y)
        assertTrue(last.x < rect.right && last.y < rect.bottom)
    }

    @Test
    fun cellIdFormatAndParseRoundTrip() {
        for (i in 1..256) {
            val code = GridMath.formatCellId(i)
            assertEquals(i, GridMath.parseCellIndex(code))
        }
    }

    @Test
    fun taskTextExtractorFindsQuotedAndKeywordStrings() {
        val candidates = TaskTextExtractor.extractCandidates(
            taskPrompt = "打開瀏覽器搜尋「Gemini Decision 2」並輸入 \"test@example.com\"",
            quickSnippets = listOf("Wusper"),
        )
        assertTrue(candidates.contains("Gemini Decision 2"))
        assertTrue(candidates.contains("test@example.com"))
        assertTrue(candidates.contains("Wusper"))
    }

    @Test
    fun allActionTypesRoundTrip() {
        assertTrue(ActionType.entries.size >= 29)
        for (a in ActionType.entries) {
            assertEquals(a, ActionType.fromId(a.id))
        }
    }
}
