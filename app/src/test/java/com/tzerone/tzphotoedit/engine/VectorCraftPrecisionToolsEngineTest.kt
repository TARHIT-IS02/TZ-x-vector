package com.tzerone.tzphotoedit.engine

import com.tzerone.tzphotoedit.engine.VectorCraftPrecisionToolsEngine.RecolorMode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableNode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableSubpath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VectorCraftPrecisionToolsEngineTest {

    @Test
    fun expandCalligraphicStroke_createsClosedRibbon() {
        val line = EditableSubpath(listOf(EditableNode(0f, 0f), EditableNode(50f, 0f), EditableNode(100f, 0f)), closed = false)
        val out = VectorCraftPrecisionToolsEngine.expandCalligraphicStroke(line, 20f, 45f)
        assertTrue(out.closed)
        assertEquals(6, out.nodes.size)
    }

    @Test
    fun createNineSliceGridSubpaths_returnsNineClosedCells() {
        val cells = VectorCraftPrecisionToolsEngine.createNineSliceGridSubpaths(0f, 0f, 100f, 100f, 0.25f)
        assertEquals(9, cells.size)
        assertTrue(cells.all { it.closed && it.nodes.size == 4 })
    }

    @Test
    fun createOrthogonalConnector_createsFourPointElbow() {
        val conn = VectorCraftPrecisionToolsEngine.createOrthogonalConnector(0f, 0f, 100f, 60f)
        assertFalse(conn.closed)
        assertEquals(4, conn.nodes.size)
        assertEquals(50f, conn.nodes[1].x, 0.01f)
        assertEquals(50f, conn.nodes[2].x, 0.01f)
    }

    @Test
    fun createTangentCircleAndWeaveGap_behaveCorrectly() {
        val circle = VectorCraftPrecisionToolsEngine.createTangentCircleSubpath(0f, 0f, 100f, 0f, segments = 24)
        assertTrue(circle.closed)
        assertEquals(24, circle.nodes.size)

        val split = VectorCraftPrecisionToolsEngine.splitForWeaveGap(circle)
        assertEquals(2, split.size)
        assertTrue(split.all { !it.closed })
    }

    @Test
    fun snapSubpathsToGrid_roundsToNearestGridMultiple() {
        val sp = EditableSubpath(listOf(EditableNode(13f, 29f), EditableNode(66f, 95f)), closed = false)
        val snapped = VectorCraftPrecisionToolsEngine.snapSubpathsToGrid(listOf(sp), 16f)
        assertEquals(16f, snapped[0].nodes[0].x, 0.01f)
        assertEquals(32f, snapped[0].nodes[0].y, 0.01f)
        assertEquals(64f, snapped[0].nodes[1].x, 0.01f)
        assertEquals(96f, snapped[0].nodes[1].y, 0.01f)
    }

    @Test
    fun extendedCharts_generateExpectedGeometry() {
        val line = VectorCraftPrecisionToolsEngine.createLineChartSubpath(0f, 0f, 200f, 100f)
        assertFalse(line.closed)
        assertEquals(6, line.nodes.size)

        val area = VectorCraftPrecisionToolsEngine.createAreaChartSubpath(0f, 0f, 200f, 100f)
        assertTrue(area.closed)
        assertEquals(8, area.nodes.size)

        val radar = VectorCraftPrecisionToolsEngine.createRadarChartSubpath(50f, 50f, 40f)
        assertTrue(radar.closed)
        assertEquals(6, radar.nodes.size)

        val donut = VectorCraftPrecisionToolsEngine.createDonutChartSubpaths(50f, 50f, 40f)
        assertEquals(2, donut.size)
        assertTrue(donut.all { it.closed })
    }

    @Test
    fun oklabRoundtripAndRecolor_areAccurate() {
        val src = 0xFF3A7BD5.toInt()
        val lab = VectorCraftPrecisionToolsEngine.argbToOklab(src)
        val back = VectorCraftPrecisionToolsEngine.oklabToArgb(lab[0], lab[1], lab[2])
        assertTrue(abs(((src shr 16) and 0xFF) - ((back shr 16) and 0xFF)) <= 2)
        assertTrue(abs(((src shr 8) and 0xFF) - ((back shr 8) and 0xFF)) <= 2)
        assertTrue(abs((src and 0xFF) - (back and 0xFF)) <= 2)

        val mid = VectorCraftPrecisionToolsEngine.mixOklab(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f)
        assertTrue(((mid shr 16) and 0xFF) in 80..180)

        for (mode in RecolorMode.values()) {
            val out = VectorCraftPrecisionToolsEngine.applyRecolor(src, mode)
            assertEquals(0xFF, (out ushr 24) and 0xFF)
        }
    }
}
