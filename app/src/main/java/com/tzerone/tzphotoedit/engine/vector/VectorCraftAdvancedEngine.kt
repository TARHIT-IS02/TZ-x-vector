package com.tzerone.tzphotoedit.engine

import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableNode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableSubpath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Advanced pure-Kotlin vector studio engine adapted from VectorCraft (Rust):
 * - flatten/src/envelope.rs (Envelope Warp: Arc, Flag, Wave, Bulge, Fish, Rise)
 * - doc/src/blend.rs (Shape & Color Blend morph interpolation)
 * - tools/src/repeat_radial.rs, repeat_grid.rs, mirror.rs (Repeat generators)
 * - graph/ (Bar Chart & Pie Chart vector generators)
 * - tools/src/direct.rs / pathops (Offset Path, Path Eraser, Magic Wand similarity, Compound helpers)
 *
 * Zero Android dependencies — 100% JVM unit-testable.
 */
object VectorCraftAdvancedEngine {

    enum class EnvelopeStyle(val label: String) {
        ARC("Arc"),
        FLAG("Flag"),
        WAVE("Wave"),
        BULGE("Bulge"),
        FISH("Fish"),
        RISE("Rise")
    }

    data class RepeatTransform(
        val offsetX: Float,
        val offsetY: Float,
        val rotationDeg: Float = 0f,
        val flipH: Boolean = false
    )

    data class BoundsBox(
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float
    ) {
        val width: Float get() = maxX - minX
        val height: Float get() = maxY - minY
        val centerX: Float get() = (minX + maxX) * 0.5f
        val centerY: Float get() = (minY + maxY) * 0.5f
    }

    // --- Bounds helper ---

    fun computeBounds(subpaths: List<EditableSubpath>): BoundsBox? {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var found = false
        for (sp in subpaths) {
            for (n in sp.nodes) {
                found = true
                if (n.x < minX) minX = n.x
                if (n.y < minY) minY = n.y
                if (n.x > maxX) maxX = n.x
                if (n.y > maxY) maxY = n.y
            }
        }
        return if (found) BoundsBox(minX, minY, maxX, maxY) else null
    }

    // --- Envelope Distort (Arc, Flag, Wave, Bulge, Fish, Rise) ---

    fun applyEnvelopeWarp(
        subpaths: List<EditableSubpath>,
        style: EnvelopeStyle,
        bend: Float
    ): List<EditableSubpath> {
        val b = computeBounds(subpaths) ?: return subpaths
        val k = bend.coerceIn(-1f, 1f)
        if (abs(k) < 1e-4f) return subpaths
        val hw = max(1f, b.width * 0.5f)
        val hh = max(1f, b.height * 0.5f)
        val cx = b.centerX
        val cy = b.centerY

        fun warpPoint(x: Float, y: Float): Pair<Float, Float> {
            val u = ((x - cx) / hw).coerceIn(-1.5f, 1.5f)
            val v = ((y - cy) / hh).coerceIn(-1.5f, 1.5f)
            return when (style) {
                EnvelopeStyle.ARC -> {
                    val dy = -k * hh * 0.55f * (1f - u * u)
                    Pair(x, y + dy)
                }
                EnvelopeStyle.FLAG -> {
                    val dy = k * hh * 0.45f * sin(u * PI.toFloat())
                    Pair(x, y + dy)
                }
                EnvelopeStyle.WAVE -> {
                    val dy = k * hh * 0.35f * sin(u * PI.toFloat() * 2f)
                    Pair(x, y + dy)
                }
                EnvelopeStyle.BULGE -> {
                    val factor = 1f + k * 0.45f * (1f - u * u)
                    val ny = cy + (y - cy) * factor.coerceIn(0.2f, 2.2f)
                    Pair(x, ny)
                }
                EnvelopeStyle.FISH -> {
                    val bulge = 1f + k * 0.5f * (1f - abs(u))
                    val ny = cy + (y - cy) * bulge.coerceIn(0.25f, 2.2f)
                    Pair(x, ny)
                }
                EnvelopeStyle.RISE -> {
                    val dy = -k * hh * 0.5f * ((u + 1f) * 0.5f)
                    Pair(x, y + dy)
                }
            }
        }

        // Subdivide long straight edges slightly before warping so curves bend smoothly
        val subdivided = subpaths.map { sp ->
            if (sp.nodes.size < 2) sp
            else {
                val outNodes = ArrayList<EditableNode>()
                val count = if (sp.closed) sp.nodes.size else sp.nodes.size - 1
                for (i in 0 until count) {
                    val a = sp.nodes[i]
                    val next = sp.nodes[(i + 1) % sp.nodes.size]
                    outNodes.add(a)
                    val dist = hypot(next.x - a.x, next.y - a.y)
                    val segs = if (!a.hasOut() && !next.hasIn() && dist > max(b.width, b.height) * 0.15f) 4 else 1
                    if (segs > 1) {
                        for (s in 1 until segs) {
                            val t = s.toFloat() / segs
                            outNodes.add(
                                EditableNode(
                                    a.x + (next.x - a.x) * t,
                                    a.y + (next.y - a.y) * t
                                )
                            )
                        }
                    }
                }
                if (!sp.closed) outNodes.add(sp.nodes.last())
                sp.copy(nodes = outNodes)
            }
        }

        return subdivided.map { sp ->
            sp.copy(
                nodes = sp.nodes.map { n ->
                    val (nx, ny) = warpPoint(n.x, n.y)
                    val (ix, iy) = warpPoint(n.ctrlInX, n.ctrlInY)
                    val (ox, oy) = warpPoint(n.ctrlOutX, n.ctrlOutY)
                    EditableNode(nx, ny, ix, iy, ox, oy)
                }
            )
        }
    }

    // --- Repeat Engines (Radial, Grid, Mirror) ---

    fun buildRadialRepeatCopies(
        count: Int,
        radius: Float,
        startAngleDeg: Float = -90f
    ): List<RepeatTransform> {
        val n = count.coerceIn(2, 64)
        val out = ArrayList<RepeatTransform>(n)
        for (i in 0 until n) {
            val stepDeg = 360f * i / n
            val rad = ((startAngleDeg + stepDeg) * PI / 180.0).toFloat()
            out.add(
                RepeatTransform(
                    offsetX = cos(rad) * radius,
                    offsetY = sin(rad) * radius,
                    rotationDeg = stepDeg
                )
            )
        }
        return out
    }

    fun buildGridRepeatCopies(
        cols: Int,
        rows: Int,
        spacingX: Float,
        spacingY: Float
    ): List<RepeatTransform> {
        val c = cols.coerceIn(1, 12)
        val r = rows.coerceIn(1, 12)
        val out = ArrayList<RepeatTransform>(c * r)
        for (row in 0 until r) {
            for (col in 0 until c) {
                if (row == 0 && col == 0) continue
                out.add(
                    RepeatTransform(
                        offsetX = col * spacingX,
                        offsetY = row * spacingY
                    )
                )
            }
        }
        return out
    }

    fun buildMirrorRepeatCopy(axisOffsetPx: Float, horizontal: Boolean = true): RepeatTransform {
        return if (horizontal) {
            RepeatTransform(offsetX = axisOffsetPx * 2f, offsetY = 0f, flipH = true)
        } else {
            RepeatTransform(offsetX = 0f, offsetY = axisOffsetPx * 2f, flipH = false)
        }
    }

    // --- Blend Engine (Morph Subpaths & Color Interpolation) ---

    fun interpolateColorArgb(c1: Int, c2: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val a1 = (c1 ushr 24) and 0xFF
        val r1 = (c1 ushr 16) and 0xFF
        val g1 = (c1 ushr 8) and 0xFF
        val b1 = c1 and 0xFF

        val a2 = (c2 ushr 24) and 0xFF
        val r2 = (c2 ushr 16) and 0xFF
        val g2 = (c2 ushr 8) and 0xFF
        val b2 = c2 and 0xFF

        val a = (a1 + (a2 - a1) * k).toInt().coerceIn(0, 255)
        val r = (r1 + (r2 - r1) * k).toInt().coerceIn(0, 255)
        val g = (g1 + (g2 - g1) * k).toInt().coerceIn(0, 255)
        val b = (b1 + (b2 - b1) * k).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    fun resampleSubpathNodes(sp: EditableSubpath, targetCount: Int): EditableSubpath {
        val n = sp.nodes.size
        val count = targetCount.coerceAtLeast(2)
        if (n < 2 || n == count) return sp
        val pts = ArrayList<EditableNode>(count)
        for (i in 0 until count) {
            val f = if (sp.closed) i.toFloat() / count else i.toFloat() / (count - 1)
            val scaled = f * if (sp.closed) n else (n - 1)
            val idx0 = scaled.toInt().coerceIn(0, n - 1)
            val idx1 = if (sp.closed) (idx0 + 1) % n else (idx0 + 1).coerceIn(0, n - 1)
            val localT = scaled - idx0
            val p0 = sp.nodes[idx0]
            val p1 = sp.nodes[idx1]
            pts.add(
                EditableNode(
                    x = p0.x + (p1.x - p0.x) * localT,
                    y = p0.y + (p1.y - p0.y) * localT
                )
            )
        }
        return EditableSubpath(pts, closed = sp.closed)
    }

    fun interpolateSubpath(from: EditableSubpath, to: EditableSubpath, t: Float): EditableSubpath {
        val k = t.coerceIn(0f, 1f)
        val count = max(from.nodes.size, to.nodes.size).coerceAtLeast(2)
        val a = resampleSubpathNodes(from, count)
        val b = resampleSubpathNodes(to, count)
        val nodes = (0 until count).map { i ->
            val na = a.nodes[i]
            val nb = b.nodes[i]
            EditableNode(
                x = na.x + (nb.x - na.x) * k,
                y = na.y + (nb.y - na.y) * k,
                ctrlInX = na.ctrlInX + (nb.ctrlInX - na.ctrlInX) * k,
                ctrlInY = na.ctrlInY + (nb.ctrlInY - na.ctrlInY) * k,
                ctrlOutX = na.ctrlOutX + (nb.ctrlOutX - na.ctrlOutX) * k,
                ctrlOutY = na.ctrlOutY + (nb.ctrlOutY - na.ctrlOutY) * k
            )
        }
        return EditableSubpath(nodes, closed = from.closed && to.closed)
    }

    fun buildBlendSteps(from: EditableSubpath, to: EditableSubpath, steps: Int): List<EditableSubpath> {
        val s = steps.coerceIn(1, 32)
        return (1..s).map { i ->
            interpolateSubpath(from, to, i.toFloat() / (s + 1))
        }
    }

    // --- Offset Path (Expand / Inset along vertex normals) ---

    fun offsetSubpaths(subpaths: List<EditableSubpath>, distancePx: Float): List<EditableSubpath> {
        if (abs(distancePx) < 1e-3f) return subpaths
        return subpaths.map { sp ->
            val n = sp.nodes.size
            if (n < 2) return@map sp
            val moved = ArrayList<EditableNode>(n)
            for (i in 0 until n) {
                val prev = sp.nodes[if (i == 0) if (sp.closed) n - 1 else 0 else i - 1]
                val cur = sp.nodes[i]
                val next = sp.nodes[if (i == n - 1) if (sp.closed) 0 else n - 1 else i + 1]
                var d1x = cur.x - prev.x
                var d1y = cur.y - prev.y
                var d2x = next.x - cur.x
                var d2y = next.y - cur.y
                val l1 = hypot(d1x, d1y)
                val l2 = hypot(d2x, d2y)
                if (l1 > 1e-4f) { d1x /= l1; d1y /= l1 }
                if (l2 > 1e-4f) { d2x /= l2; d2y /= l2 }
                var nx = (d1y + d2y) * 0.5f
                var ny = -(d1x + d2x) * 0.5f
                val nl = hypot(nx, ny)
                if (nl < 1e-4f) {
                    nx = d2y
                    ny = -d2x
                } else {
                    nx /= nl
                    ny /= nl
                }
                val ox = nx * distancePx
                val oy = ny * distancePx
                moved.add(
                    EditableNode(
                        cur.x + ox,
                        cur.y + oy,
                        cur.ctrlInX + ox,
                        cur.ctrlInY + oy,
                        cur.ctrlOutX + ox,
                        cur.ctrlOutY + oy
                    )
                )
            }
            sp.copy(nodes = moved)
        }
    }

    // --- Path Eraser (Remove anchors inside circular brush) ---

    fun eraseNodesInRadius(
        subpaths: List<EditableSubpath>,
        cx: Float,
        cy: Float,
        radius: Float
    ): List<EditableSubpath> {
        val out = ArrayList<EditableSubpath>()
        for (sp in subpaths) {
            val remaining = sp.nodes.filter { hypot(it.x - cx, it.y - cy) > radius }
            val minKeep = if (sp.closed) 3 else 2
            if (remaining.size >= minKeep) {
                out.add(sp.copy(nodes = remaining))
            }
        }
        return out
    }

    // --- Magic Wand Color Similarity (Euclidean RGB distance scaled 0..100) ---

    fun isColorSimilar(c1: Int, c2: Int, tolerancePct: Int): Boolean {
        val r1 = (c1 ushr 16) and 0xFF
        val g1 = (c1 ushr 8) and 0xFF
        val b1 = c1 and 0xFF
        val r2 = (c2 ushr 16) and 0xFF
        val g2 = (c2 ushr 8) and 0xFF
        val b2 = c2 and 0xFF
        val dist = sqrt(((r1 - r2) * (r1 - r2) + (g1 - g2) * (g1 - g2) + (b1 - b2) * (b1 - b2)).toDouble())
        val maxDist = 441.6729559300637 // sqrt(255^2 * 3)
        val normPct = (dist / maxDist) * 100.0
        return normPct <= tolerancePct.coerceIn(0, 100)
    }

    // --- Graph / Chart Vector Generators (adapted from VectorCraft graph/ crate) ---

    fun createBarChartSubpaths(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        values: List<Float> = listOf(0.45f, 0.85f, 0.62f, 0.95f, 0.55f)
    ): List<EditableSubpath> {
        if (values.isEmpty()) return emptyList()
        val maxVal = values.maxOrNull()?.coerceAtLeast(1e-3f) ?: 1f
        val slotW = width / values.size
        val barW = slotW * 0.68f
        val gap = (slotW - barW) * 0.5f
        return values.mapIndexed { idx, v ->
            val bx = x + idx * slotW + gap
            val bh = (v.coerceAtLeast(0.05f) / maxVal) * height
            val by = y + height - bh
            EditableSubpath(
                nodes = listOf(
                    EditableNode(bx, by),
                    EditableNode(bx + barW, by),
                    EditableNode(bx + barW, y + height),
                    EditableNode(bx, y + height)
                ),
                closed = true
            )
        }
    }

    fun createPieChartSubpaths(
        cx: Float,
        cy: Float,
        radius: Float,
        values: List<Float> = listOf(35f, 25f, 22f, 18f)
    ): List<EditableSubpath> {
        val total = values.sum().coerceAtLeast(1e-3f)
        var startDeg = -90f
        val out = ArrayList<EditableSubpath>(values.size)
        for (v in values) {
            val sweep = (v.coerceAtLeast(0.1f) / total) * 360f
            val steps = max(4, (sweep / 10f).toInt())
            val nodes = ArrayList<EditableNode>(steps + 2)
            nodes.add(EditableNode(cx, cy))
            for (s in 0..steps) {
                val a = ((startDeg + sweep * s / steps) * PI / 180.0).toFloat()
                nodes.add(EditableNode(cx + cos(a) * radius, cy + sin(a) * radius))
            }
            out.add(EditableSubpath(nodes, closed = true))
            startDeg += sweep
        }
        return out
    }
}
