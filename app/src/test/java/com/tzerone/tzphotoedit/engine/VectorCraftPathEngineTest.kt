package com.tzerone.tzphotoedit.engine

import com.tzerone.tzphotoedit.engine.VectorCraftPathEngine.AverageAxis
import com.tzerone.tzphotoedit.engine.VectorCraftPathEngine.LiquifyMode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableNode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableSubpath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VectorCraftPathEngineTest {

    private fun squareSubpath(): List<EditableSubpath> = listOf(
        EditableSubpath(
            nodes = listOf(
                EditableNode(0f, 0f),
                EditableNode(100f, 0f),
                EditableNode(100f, 100f),
                EditableNode(0f, 100f)
            ),
            closed = true
        )
    )

    @Test
    fun breakAnchorHandles_createsIndependentHandlesOnSharpCorner() {
        val result = VectorCraftPathEngine.breakAnchorHandles(squareSubpath(), 0, 1)
        val node = result[0].nodes[1]
        assertTrue(node.hasIn() || node.hasOut())
    }

    @Test
    fun reverseSubpath_reversesNodeOrderAndSwapsHandles() {
        val sp = listOf(
            EditableSubpath(
                nodes = listOf(
                    EditableNode(0f, 0f, -5f, 0f, 5f, 0f),
                    EditableNode(10f, 0f, 8f, 2f, 12f, -2f)
                ),
                closed = false
            )
        )
        val rev = VectorCraftPathEngine.reverseSubpath(sp, 0)[0]
        assertEquals(10f, rev.nodes[0].x, 1e-4f)
        assertEquals(12f, rev.nodes[0].ctrlInX, 1e-4f)
        assertEquals(8f, rev.nodes[0].ctrlOutX, 1e-4f)
        assertEquals(0f, rev.nodes[1].x, 1e-4f)
    }

    @Test
    fun joinOpenEndpoints_closesSingleOpenSubpath() {
        val open = listOf(
            EditableSubpath(
                nodes = listOf(EditableNode(0f, 0f), EditableNode(50f, 0f), EditableNode(2f, 2f)),
                closed = false
            )
        )
        val joined = VectorCraftPathEngine.joinOpenEndpoints(open, tolerance = 10f)
        assertEquals(1, joined.size)
        assertTrue(joined[0].closed)
    }

    @Test
    fun averageNodes_alignsYToCentroidForHorizontal() {
        val sp = listOf(
            EditableSubpath(
                nodes = listOf(EditableNode(0f, 0f), EditableNode(50f, 20f), EditableNode(100f, 40f)),
                closed = false
            )
        )
        val avg = VectorCraftPathEngine.averageNodes(sp, 0, AverageAxis.HORIZONTAL)[0]
        assertEquals(20f, avg.nodes[0].y, 1e-4f)
        assertEquals(20f, avg.nodes[1].y, 1e-4f)
        assertEquals(20f, avg.nodes[2].y, 1e-4f)
    }

    @Test
    fun splitSubpathAtNode_splitsClosedIntoOpenAndOpenIntoTwo() {
        val closedSplit = VectorCraftPathEngine.splitSubpathAtNode(squareSubpath(), 0, 1)
        assertEquals(1, closedSplit.size)
        assertFalse(closedSplit[0].closed)
        assertEquals(5, closedSplit[0].nodes.size)

        val open = listOf(
            EditableSubpath(
                nodes = listOf(EditableNode(0f, 0f), EditableNode(50f, 0f), EditableNode(100f, 0f)),
                closed = false
            )
        )
        val openSplit = VectorCraftPathEngine.splitSubpathAtNode(open, 0, 1)
        assertEquals(2, openSplit.size)
    }

    @Test
    fun simplifySubpath_reducesCollinearRedundantAnchors() {
        val line = listOf(
            EditableSubpath(
                nodes = (0..10).map { EditableNode(it * 10f, 0f) },
                closed = false
            )
        )
        val simplified = VectorCraftPathEngine.simplifySubpath(line, 0, tolerancePx = 1f)
        assertEquals(2, simplified[0].nodes.size)
    }

    @Test
    fun roundAllCorners_roundsMultipleCorners() {
        val rounded = VectorCraftPathEngine.roundAllCorners(squareSubpath(), 0.4f)
        assertTrue(rounded[0].nodes.size > 4)
    }

    @Test
    fun outlineStrokeToSubpaths_createsTwoRingsForClosedPath() {
        val outlined = VectorCraftPathEngine.outlineStrokeToSubpaths(squareSubpath(), 10f)
        assertEquals(2, outlined.size)
        assertTrue(outlined.all { it.closed && it.nodes.size >= 4 })
    }

    @Test
    fun sliceSubpathsWithLine_splitsSquareIntoTwoHalves() {
        val sliced = VectorCraftPathEngine.sliceSubpathsWithLine(squareSubpath(), -10f, 50f, 110f, 50f)
        assertEquals(2, sliced.size)
        assertTrue(sliced.all { it.closed && it.nodes.size >= 4 })
    }

    @Test
    fun shearAndReflect_transformGeometryCorrectly() {
        val sheared = VectorCraftPathEngine.shearSubpaths(squareSubpath(), 0.5f, 0f)[0]
        assertTrue(abs(sheared.nodes[0].x - sheared.nodes[3].x) > 10f)

        val reflected = VectorCraftPathEngine.reflectSubpaths(squareSubpath(), horizontal = true)[0]
        assertEquals(100f, reflected.nodes[0].x, 1e-4f)
        assertEquals(0f, reflected.nodes[1].x, 1e-4f)
    }

    @Test
    fun applyLiquify_allModesModifyPointsSafelyWithoutNaN() {
        val sp = squareSubpath()
        for (mode in LiquifyMode.values()) {
            val res = VectorCraftPathEngine.applyLiquify(
                subpaths = sp,
                cx = 50f,
                cy = 50f,
                radius = 90f,
                intensity = 0.8f,
                mode = mode,
                dragDx = 15f,
                dragDy = 5f
            )
            assertEquals(1, res.size)
            for (n in res[0].nodes) {
                assertTrue(n.x.isFinite() && n.y.isFinite())
                assertTrue(n.ctrlInX.isFinite() && n.ctrlInY.isFinite())
                assertTrue(n.ctrlOutX.isFinite() && n.ctrlOutY.isFinite())
            }
        }
    }

    @Test
    fun parametricPrimitives_produceValidSubpaths() {
        assertEquals(25, VectorCraftPathEngine.createArcSubpath(0f, 0f, 50f, 50f, 0f, 180f, 24).nodes.size)
        assertTrue(VectorCraftPathEngine.createSpiralSubpath(0f, 0f, 100f, turns = 3f).nodes.size > 20)
        assertEquals(6, VectorCraftPathEngine.createPolygonSubpath(0f, 0f, 50f, sides = 6).nodes.size)
        assertEquals(10, VectorCraftPathEngine.createStarSubpath(0f, 0f, 50f, 25f, points = 5).nodes.size)
        assertEquals(8, VectorCraftPathEngine.createGridSubpaths(0f, 0f, 100f, 100f, cols = 3, rows = 3).size)
    }
}
