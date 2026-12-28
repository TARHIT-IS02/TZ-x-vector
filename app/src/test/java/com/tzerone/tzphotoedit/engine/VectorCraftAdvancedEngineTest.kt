package com.tzerone.tzphotoedit.engine

import com.tzerone.tzphotoedit.engine.VectorCraftAdvancedEngine.EnvelopeStyle
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableNode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableSubpath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VectorCraftAdvancedEngineTest {

    private fun rectSubpath(x: Float = 0f, y: Float = 0f, w: Float = 100f, h: Float = 60f): EditableSubpath =
        EditableSubpath(
            nodes = listOf(
                EditableNode(x, y),
                EditableNode(x + w, y),
                EditableNode(x + w, y + h),
                EditableNode(x, y + h)
            ),
            closed = true
        )

    @Test
    fun computeBounds_returnsExactExtents() {
        val bb = VectorCraftAdvancedEngine.computeBounds(listOf(rectSubpath(10f, 20f, 80f, 40f)))
        assertNotNull(bb)
        assertEquals(10f, bb!!.minX, 0.01f)
        assertEquals(20f, bb.minY, 0.01f)
        assertEquals(90f, bb.maxX, 0.01f)
        assertEquals(60f, bb.maxY, 0.01f)
        assertEquals(50f, bb.centerX, 0.01f)
        assertEquals(40f, bb.centerY, 0.01f)
    }

    @Test
    fun applyEnvelopeWarp_allStylesTransformWithoutNaN() {
        val base = listOf(rectSubpath())
        for (style in EnvelopeStyle.values()) {
            val warped = VectorCraftAdvancedEngine.applyEnvelopeWarp(base, style, 0.5f)
            assertEquals(1, warped.size)
            assertTrue(warped[0].nodes.size >= 4)
            for (n in warped[0].nodes) {
                assertFalse("${style.name} produced NaN X", n.x.isNaN())
                assertFalse("${style.name} produced NaN Y", n.y.isNaN())
            }
        }
    }

    @Test
    fun applyEnvelopeWarp_zeroAmountReturnsIdentity() {
        val base = listOf(rectSubpath())
        val warped = VectorCraftAdvancedEngine.applyEnvelopeWarp(base, EnvelopeStyle.ARC, 0f)
        assertEquals(base, warped)
    }

    @Test
    fun buildRadialRepeatCopies_generatesExpectedCountAndRotations() {
        val copies = VectorCraftAdvancedEngine.buildRadialRepeatCopies(count = 6, radius = 100f)
        assertEquals(6, copies.size)
        assertEquals(0f, copies[0].rotationDeg, 0.01f)
        assertEquals(60f, copies[1].rotationDeg, 0.01f)
        assertEquals(300f, copies[5].rotationDeg, 0.01f)
    }

    @Test
    fun buildGridRepeatCopies_generatesColsByRows() {
        val copies = VectorCraftAdvancedEngine.buildGridRepeatCopies(cols = 3, rows = 2, spacingX = 50f, spacingY = 40f)
        // (0,0) is skipped because it is the original shape; 3*2 - 1 = 5 copies
        assertEquals(5, copies.size)
        assertEquals(50f, copies[0].offsetX, 0.01f)
        assertEquals(0f, copies[0].offsetY, 0.01f)
        assertEquals(100f, copies[1].offsetX, 0.01f)
        assertEquals(40f, copies[2].offsetY, 0.01f)
    }

    @Test
    fun buildMirrorRepeatCopy_setsFlipH() {
        val tf = VectorCraftAdvancedEngine.buildMirrorRepeatCopy(axisOffsetPx = 60f, horizontal = true)
        assertTrue(tf.flipH)
        assertEquals(120f, tf.offsetX, 0.01f)
        assertEquals(0f, tf.offsetY, 0.01f)
    }

    @Test
    fun interpolateColorArgb_blendsMidpoint() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val mid = VectorCraftAdvancedEngine.interpolateColorArgb(black, white, 0.5f)
        val r = (mid shr 16) and 0xFF
        val g = (mid shr 8) and 0xFF
        val b = mid and 0xFF
        assertTrue(r in 126..129)
        assertTrue(g in 126..129)
        assertTrue(b in 126..129)
    }

    @Test
    fun buildBlendSteps_createsIntermediateSubpaths() {
        val a = rectSubpath(0f, 0f, 100f, 100f)
        val b = rectSubpath(100f, 0f, 100f, 100f)
        val steps = VectorCraftAdvancedEngine.buildBlendSteps(a, b, steps = 3)
        assertEquals(3, steps.size)
        val midFirstX = steps[1].nodes[0].x
        assertTrue("Expected midpoint X ~50, got $midFirstX", abs(midFirstX - 50f) < 1f)
    }

    @Test
    fun offsetSubpaths_expandsPositiveAndShrinksNegative() {
        val base = listOf(rectSubpath(0f, 0f, 100f, 100f))
        val expanded = VectorCraftAdvancedEngine.offsetSubpaths(base, 10f)
        val shrunk = VectorCraftAdvancedEngine.offsetSubpaths(base, -10f)
        val bbExp = VectorCraftAdvancedEngine.computeBounds(expanded)!!
        val bbShr = VectorCraftAdvancedEngine.computeBounds(shrunk)!!
        assertTrue(bbExp.width > 100f)
        assertTrue(bbShr.width < 100f)
    }

    @Test
    fun eraseNodesInRadius_removesOnlyNodesInsideRadius() {
        val sp = EditableSubpath(
            nodes = listOf(
                EditableNode(0f, 0f),
                EditableNode(5f, 5f),
                EditableNode(100f, 0f),
                EditableNode(100f, 100f)
            ),
            closed = false
        )
        val res = VectorCraftAdvancedEngine.eraseNodesInRadius(listOf(sp), cx = 2f, cy = 2f, radius = 15f)
        assertEquals(1, res.size)
        assertEquals(2, res[0].nodes.size)
    }

    @Test
    fun isColorSimilar_respectsTolerance() {
        val red = 0xFFFF0000.toInt()
        val nearRed = 0xFFFA0505.toInt()
        val blue = 0xFF0000FF.toInt()
        assertTrue(VectorCraftAdvancedEngine.isColorSimilar(red, nearRed, tolerancePct = 10))
        assertFalse(VectorCraftAdvancedEngine.isColorSimilar(red, blue, tolerancePct = 10))
    }

    @Test
    fun createBarChartAndPieChart_produceClosedVectorSubpaths() {
        val bars = VectorCraftAdvancedEngine.createBarChartSubpaths(0f, 0f, 200f, 100f, listOf(10f, 30f, 20f))
        assertEquals(3, bars.size)
        assertTrue(bars.all { it.closed && it.nodes.size == 4 })

        val pie = VectorCraftAdvancedEngine.createPieChartSubpaths(100f, 100f, 80f, listOf(50f, 25f, 25f))
        assertEquals(3, pie.size)
        assertTrue(pie.all { it.closed && it.nodes.size >= 4 })
    }
}
