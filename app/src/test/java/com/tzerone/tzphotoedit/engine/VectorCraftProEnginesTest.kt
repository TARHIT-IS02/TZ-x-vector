package com.tzerone.tzphotoedit.engine

import com.tzerone.tzphotoedit.engine.VectorCraftColorAndSelectionEngine.HarmonyRule
import com.tzerone.tzphotoedit.engine.VectorCraftDistortAndMeshEngine.PerspectiveTilt
import com.tzerone.tzphotoedit.engine.VectorCraftDistortAndMeshEngine.PuppetPin
import com.tzerone.tzphotoedit.engine.VectorCraftDistortAndMeshEngine.WidthProfile
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableNode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableSubpath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VectorCraftProEnginesTest {

    private fun square(size: Float = 100f): EditableSubpath = EditableSubpath(
        nodes = listOf(
            EditableNode(0f, 0f),
            EditableNode(size, 0f),
            EditableNode(size, size),
            EditableNode(0f, size)
        ),
        closed = true
    )

    @Test
    fun inspectSubpaths_computesExactSquareMetrics() {
        val info = VectorCraftMathAndMeasureEngine.inspectSubpaths(listOf(square(100f)))
        assertEquals(1, info.subpathCount)
        assertEquals(4, info.anchorCount)
        assertEquals(1, info.closedCount)
        assertEquals(400f, info.totalLengthPx, 0.1f)
        assertEquals(10000f, info.enclosedAreaPx2, 1f)
        assertEquals(50f, info.centroidX, 0.1f)
        assertEquals(50f, info.centroidY, 0.1f)
    }

    @Test
    fun generateContourRings_returnsOriginalPlusRequestedRings() {
        val rings = VectorCraftMathAndMeasureEngine.generateContourRings(listOf(square()), ringCount = 3, stepDistancePx = 8f)
        assertEquals(4, rings.size)
    }

    @Test
    fun extendOpenPath_movesEndpointsOutward() {
        val line = EditableSubpath(listOf(EditableNode(10f, 0f), EditableNode(50f, 0f)), closed = false)
        val ext = VectorCraftMathAndMeasureEngine.extendOpenPath(listOf(line), 0, 10f, 15f)
        assertEquals(0f, ext[0].nodes[0].x, 0.01f)
        assertEquals(65f, ext[0].nodes[1].x, 0.01f)
    }

    @Test
    fun slideAnchorAlongPath_movesNodeTowardNeighbor() {
        val res = VectorCraftMathAndMeasureEngine.slideAnchorAlongPath(listOf(square(100f)), 0, 0, 0.5f)
        assertEquals(50f, res[0].nodes[0].x, 0.01f)
        assertEquals(0f, res[0].nodes[0].y, 0.01f)
    }

    @Test
    fun createThreePointArc_startsAndEndsAtGivenPoints() {
        val arc = VectorCraftMathAndMeasureEngine.createThreePointArc(0f, 100f, 50f, 0f, 100f, 100f, segments = 16)
        assertFalse(arc.closed)
        assertEquals(0f, arc.nodes.first().x, 0.5f)
        assertEquals(100f, arc.nodes.last().x, 0.5f)
    }

    @Test
    fun distributeAlongPath_returnsCountPlacements() {
        val placements = VectorCraftMathAndMeasureEngine.distributeAlongPath(square(100f), count = 8)
        assertEquals(8, placements.size)
    }

    @Test
    fun createDimensionAndIsometricBox_returnExpectedSubpathCounts() {
        val dim = VectorCraftMathAndMeasureEngine.createDimensionSubpaths(0f, 0f, 100f, 0f)
        assertEquals(5, dim.size)
        val iso = VectorCraftMathAndMeasureEngine.createIsometricBoxSubpaths(50f, 50f, 40f)
        assertEquals(3, iso.size)
        assertTrue(iso.all { it.closed && it.nodes.size == 4 })
    }

    @Test
    fun applyPerspectiveTilt_allModesFinite() {
        val base = listOf(square(100f))
        for (mode in PerspectiveTilt.values()) {
            val res = VectorCraftDistortAndMeshEngine.applyPerspectiveTilt(base, mode, 0.5f)
            assertEquals(4, res[0].nodes.size)
            assertTrue(res[0].nodes.all { !it.x.isNaN() && !it.y.isNaN() })
        }
    }

    @Test
    fun applyPuppetWarp_shiftsNearPinNodes() {
        val pin = PuppetPin(anchorX = 0f, anchorY = 0f, targetX = 20f, targetY = 0f, radius = 80f)
        val res = VectorCraftDistortAndMeshEngine.applyPuppetWarp(listOf(square(100f)), listOf(pin))
        assertTrue(res[0].nodes[0].x > 10f)
    }

    @Test
    fun smoothChaikinAndSimplifyDP_workAsExpected() {
        val smoothed = VectorCraftDistortAndMeshEngine.smoothSubpathChaikin(square(100f), iterations = 1)
        assertEquals(8, smoothed.nodes.size)

        val collinear = listOf(
            EditableNode(0f, 0f),
            EditableNode(25f, 0f),
            EditableNode(50f, 0f),
            EditableNode(75f, 0f),
            EditableNode(100f, 0f)
        )
        val simp = VectorCraftDistortAndMeshEngine.simplifyDouglasPeucker(collinear, epsilonPx = 1f)
        assertEquals(2, simp.size)
    }

    @Test
    fun expandVariableWidthStroke_returnsClosedOutline() {
        val line = EditableSubpath(listOf(EditableNode(0f, 0f), EditableNode(50f, 0f), EditableNode(100f, 0f)), closed = false)
        for (profile in WidthProfile.values()) {
            val out = VectorCraftDistortAndMeshEngine.expandVariableWidthStroke(line, 20f, profile)
            assertTrue(out.closed)
            assertEquals(6, out.nodes.size)
        }
    }

    @Test
    fun gearAndSuperellipse_generateClosedShapes() {
        val gear = VectorCraftDistortAndMeshEngine.createGearSubpath(50f, 50f, 40f, teeth = 8)
        assertTrue(gear.closed)
        assertEquals(32, gear.nodes.size)

        val sq = VectorCraftDistortAndMeshEngine.createSuperellipseSubpath(50f, 50f, 40f, 40f, power = 4f, segments = 32)
        assertTrue(sq.closed)
        assertEquals(32, sq.nodes.size)
    }

    @Test
    fun colorHarmonyAndWcagContrast_areAccurate() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val ratio = VectorCraftColorAndSelectionEngine.wcagContrastRatio(black, white)
        assertTrue("Expected ~21:1, got $ratio", abs(ratio - 21.0) < 0.2)

        for (rule in HarmonyRule.values()) {
            val pal = VectorCraftColorAndSelectionEngine.generateHarmonyPalette(0xFF3366CC.toInt(), rule)
            assertTrue(pal.size >= 2)
        }
    }

    @Test
    fun lassoPointInPolygonAndScatter_workCorrectly() {
        val poly = listOf(0f to 0f, 100f to 0f, 100f to 100f, 0f to 100f)
        assertTrue(VectorCraftColorAndSelectionEngine.isPointInPolygon(50f, 50f, poly))
        assertFalse(VectorCraftColorAndSelectionEngine.isPointInPolygon(150f, 50f, poly))

        val scatter = VectorCraftColorAndSelectionEngine.generateSymbolScatter(6, 100f, seed = 7)
        assertEquals(6, scatter.size)
    }
}
