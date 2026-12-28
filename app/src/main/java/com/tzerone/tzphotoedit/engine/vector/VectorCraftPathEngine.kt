package com.tzerone.tzphotoedit.engine

import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableNode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableSubpath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin VectorCraft-inspired vector geometry & path editing kernel for TZ Photo Edit.
 *
 * Reference algorithms adapted from VectorCraft (Rust):
 * - tools/src/direct.rs (handle breaking, averaging, joining, reversing)
 * - tools/src/corners.rs (live corners across all corner anchors)
 * - tools/src/distort/liquify.rs (Warp, Twirl, Pucker, Bloat, Scallop, Crystallize, Wrinkle)
 * - tools/src/cut.rs (Scissors split, Knife line cut)
 * - tools/src/shape.rs (Arc, Spiral, Polygon, Star, Grid parametric primitives)
 *
 * Zero Android framework dependencies — 100% JVM unit-testable.
 */
object VectorCraftPathEngine {

    enum class AverageAxis(val label: String) {
        HORIZONTAL("Horizontal (Y)"),
        VERTICAL("Vertical (X)"),
        BOTH("Both (Center)")
    }

    enum class LiquifyMode(val label: String) {
        WARP("Warp"),
        TWIRL("Twirl"),
        PUCKER("Pucker"),
        BLOAT("Bloat"),
        SCALLOP("Scallop"),
        CRYSTALLIZE("Crystallize"),
        WRINKLE("Wrinkle")
    }

    /**
     * Breaks/unlinks tangent symmetry on a single anchor so ctrlIn and ctrlOut can be moved independently.
     * If the anchor is currently a sharp corner, creates gentle orthogonal handles ready to drag.
     */
    fun breakAnchorHandles(
        subpaths: List<EditableSubpath>,
        subpathIdx: Int,
        nodeIdx: Int
    ): List<EditableSubpath> {
        if (subpathIdx !in subpaths.indices) return subpaths
        val sp = subpaths[subpathIdx]
        val n = sp.nodes.size
        if (nodeIdx !in 0 until n) return subpaths
        val node = sp.nodes[nodeIdx]

        val prev = sp.nodes.getOrNull(if (nodeIdx == 0) if (sp.closed) n - 1 else -1 else nodeIdx - 1)
        val next = sp.nodes.getOrNull(if (nodeIdx == n - 1) if (sp.closed) 0 else -1 else nodeIdx + 1)

        val nextNode = if (node.hasIn() || node.hasOut()) {
            // Slightly deflect out-handle by 18 degrees to visibly break collinearity
            val inDx = node.ctrlInX - node.x
            val inDy = node.ctrlInY - node.y
            val outDx = node.ctrlOutX - node.x
            val outDy = node.ctrlOutY - node.y
            val ang = 0.314f
            val ca = cos(ang)
            val sa = sin(ang)
            if (node.hasOut()) {
                node.copy(
                    ctrlOutX = node.x + (outDx * ca - outDy * sa),
                    ctrlOutY = node.y + (outDx * sa + outDy * ca)
                )
            } else {
                node.copy(
                    ctrlInX = node.x + (inDx * ca - inDy * sa),
                    ctrlInY = node.y + (inDx * sa + inDy * ca)
                )
            }
        } else {
            val prevLen = if (prev != null) hypot(prev.x - node.x, prev.y - node.y) * 0.28f else 0f
            val nextLen = if (next != null) hypot(next.x - node.x, next.y - node.y) * 0.28f else 0f
            val inX = if (prev != null && prevLen > 1e-3f) {
                val d = hypot(prev.x - node.x, prev.y - node.y)
                node.x + (prev.x - node.x) / d * prevLen
            } else node.x
            val inY = if (prev != null && prevLen > 1e-3f) {
                val d = hypot(prev.x - node.x, prev.y - node.y)
                node.y + (prev.y - node.y) / d * prevLen
            } else node.y
            val outX = if (next != null && nextLen > 1e-3f) {
                val d = hypot(next.x - node.x, next.y - node.y)
                node.x + (next.x - node.x) / d * nextLen
            } else node.x
            val outY = if (next != null && nextLen > 1e-3f) {
                val d = hypot(next.x - node.x, next.y - node.y)
                node.y + (next.y - node.y) / d * nextLen
            } else node.y
            node.copy(ctrlInX = inX, ctrlInY = inY, ctrlOutX = outX, ctrlOutY = outY)
        }

        val updatedNodes = sp.nodes.toMutableList()
        updatedNodes[nodeIdx] = nextNode
        val out = subpaths.toMutableList()
        out[subpathIdx] = sp.copy(nodes = updatedNodes)
        return out
    }

    /**
     * Reverses the winding direction of a subpath while swapping each node's ctrlIn and ctrlOut handles.
     */
    fun reverseSubpath(
        subpaths: List<EditableSubpath>,
        subpathIdx: Int
    ): List<EditableSubpath> {
        if (subpathIdx !in subpaths.indices) return subpaths
        val sp = subpaths[subpathIdx]
        if (sp.nodes.size < 2) return subpaths
        val reversed = sp.nodes.asReversed().map { n ->
            EditableNode(
                x = n.x,
                y = n.y,
                ctrlInX = n.ctrlOutX,
                ctrlInY = n.ctrlOutY,
                ctrlOutX = n.ctrlInX,
                ctrlOutY = n.ctrlInY
            )
        }
        val out = subpaths.toMutableList()
        out[subpathIdx] = sp.copy(nodes = reversed)
        return out
    }

    /**
     * Joins open endpoints across subpaths (or closes a single open subpath if its endpoints are within tolerance).
     */
    fun joinOpenEndpoints(
        subpaths: List<EditableSubpath>,
        tolerance: Float = Float.POSITIVE_INFINITY
    ): List<EditableSubpath> {
        if (subpaths.isEmpty()) return subpaths
        val out = subpaths.toMutableList()
        val openIndices = out.indices.filter { !out[it].closed && out[it].nodes.size >= 2 }
        if (openIndices.isEmpty()) return subpaths

        if (openIndices.size == 1) {
            val idx = openIndices[0]
            val sp = out[idx]
            val first = sp.nodes.first()
            val last = sp.nodes.last()
            if (hypot(first.x - last.x, first.y - last.y) <= tolerance) {
                out[idx] = sp.copy(closed = true)
            }
            return out
        }

        // Join first two open subpaths by connecting their closest pair of endpoints
        val idxA = openIndices[0]
        val idxB = openIndices[1]
        val a = out[idxA].nodes
        val b = out[idxB].nodes

        val dEndStart = hypot(a.last().x - b.first().x, a.last().y - b.first().y)
        val dEndEnd = hypot(a.last().x - b.last().x, a.last().y - b.last().y)
        val dStartStart = hypot(a.first().x - b.first().x, a.first().y - b.first().y)
        val dStartEnd = hypot(a.first().x - b.last().x, a.first().y - b.last().y)
        val minDist = min(min(dEndStart, dEndEnd), min(dStartStart, dStartEnd))
        if (minDist > tolerance) return subpaths

        val revB = b.asReversed().map {
            EditableNode(it.x, it.y, it.ctrlOutX, it.ctrlOutY, it.ctrlInX, it.ctrlInY)
        }
        val revA = a.asReversed().map {
            EditableNode(it.x, it.y, it.ctrlOutX, it.ctrlOutY, it.ctrlInX, it.ctrlInY)
        }

        val merged = when (minDist) {
            dEndStart -> a + b
            dEndEnd -> a + revB
            dStartStart -> revA + b
            else -> b + a
        }
        out[idxA] = EditableSubpath(merged, closed = false)
        out.removeAt(idxB)
        return out
    }

    /**
     * Averages all anchors of a subpath (or a subset of indices) along X, Y, or both to their centroid.
     */
    fun averageNodes(
        subpaths: List<EditableSubpath>,
        subpathIdx: Int,
        axis: AverageAxis,
        nodeIndices: Set<Int>? = null
    ): List<EditableSubpath> {
        if (subpathIdx !in subpaths.indices) return subpaths
        val sp = subpaths[subpathIdx]
        val targets = (nodeIndices ?: sp.nodes.indices.toSet()).filter { it in sp.nodes.indices }
        if (targets.size < 2) return subpaths

        var sx = 0f
        var sy = 0f
        for (i in targets) {
            sx += sp.nodes[i].x
            sy += sp.nodes[i].y
        }
        val avgX = sx / targets.size
        val avgY = sy / targets.size
        val targetSet = targets.toSet()

        val nextNodes = sp.nodes.mapIndexed { idx, node ->
            if (idx !in targetSet) node
            else {
                val nx = if (axis == AverageAxis.VERTICAL || axis == AverageAxis.BOTH) avgX else node.x
                val ny = if (axis == AverageAxis.HORIZONTAL || axis == AverageAxis.BOTH) avgY else node.y
                val dx = nx - node.x
                val dy = ny - node.y
                EditableNode(
                    x = nx,
                    y = ny,
                    ctrlInX = node.ctrlInX + dx,
                    ctrlInY = node.ctrlInY + dy,
                    ctrlOutX = node.ctrlOutX + dx,
                    ctrlOutY = node.ctrlOutY + dy
                )
            }
        }
        val out = subpaths.toMutableList()
        out[subpathIdx] = sp.copy(nodes = nextNodes)
        return out
    }

    /**
     * Scissors tool: splits a subpath cleanly at the given anchor index.
     * - Closed subpath -> becomes open subpath starting and ending at [nodeIdx] (duplicating the anchor).
     * - Open subpath (interior node) -> splits into two separate open subpaths.
     */
    fun splitSubpathAtNode(
        subpaths: List<EditableSubpath>,
        subpathIdx: Int,
        nodeIdx: Int
    ): List<EditableSubpath> {
        if (subpathIdx !in subpaths.indices) return subpaths
        val sp = subpaths[subpathIdx]
        val n = sp.nodes.size
        if (n < 2 || nodeIdx !in 0 until n) return subpaths

        val out = subpaths.toMutableList()
        if (sp.closed) {
            if (n < 3) return subpaths
            val rotated = ArrayList<EditableNode>(n + 1)
            for (k in 0 until n) {
                rotated.add(sp.nodes[(nodeIdx + k) % n])
            }
            val start = sp.nodes[nodeIdx]
            rotated.add(start.copy(ctrlOutX = start.x, ctrlOutY = start.y))
            rotated[0] = start.copy(ctrlInX = start.x, ctrlInY = start.y)
            out[subpathIdx] = EditableSubpath(rotated, closed = false)
            return out
        }

        if (nodeIdx == 0 || nodeIdx == n - 1) return subpaths
        val left = sp.nodes.subList(0, nodeIdx + 1).toMutableList()
        val right = sp.nodes.subList(nodeIdx, n).toMutableList()
        left[left.lastIndex] = left.last().copy(ctrlOutX = left.last().x, ctrlOutY = left.last().y)
        right[0] = right[0].copy(ctrlInX = right[0].x, ctrlInY = right[0].y)
        out[subpathIdx] = EditableSubpath(left, closed = false)
        out.add(subpathIdx + 1, EditableSubpath(right, closed = false))
        return out
    }

    /**
     * Simplifies a subpath using iterative Ramer-Douglas-Peucker to reduce anchor count
     * while preserving overall silhouette and sharp corners.
     */
    fun simplifySubpath(
        subpaths: List<EditableSubpath>,
        subpathIdx: Int,
        tolerancePx: Float
    ): List<EditableSubpath> {
        if (subpathIdx !in subpaths.indices) return subpaths
        val sp = subpaths[subpathIdx]
        val minKeep = if (sp.closed) 3 else 2
        if (sp.nodes.size <= minKeep || tolerancePx <= 0f) return subpaths

        val pts = sp.nodes
        val n = pts.size
        val keep = BooleanArray(n)
        keep[0] = true
        keep[n - 1] = true

        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to (n - 1))
        while (stack.isNotEmpty()) {
            val (s, e) = stack.removeLast()
            if (e - s <= 1) continue
            val ax = pts[s].x
            val ay = pts[s].y
            val bx = pts[e].x
            val by = pts[e].y
            var maxD = -1f
            var splitIdx = -1
            for (i in s + 1 until e) {
                val d = pointToSegmentDist(pts[i].x, pts[i].y, ax, ay, bx, by)
                if (d > maxD) {
                    maxD = d
                    splitIdx = i
                }
            }
            if (maxD > tolerancePx && splitIdx != -1) {
                keep[splitIdx] = true
                stack.addLast(s to splitIdx)
                stack.addLast(splitIdx to e)
            }
        }

        val kept = pts.filterIndexed { i, _ -> keep[i] }
        if (kept.size < minKeep) return subpaths
        val out = subpaths.toMutableList()
        out[subpathIdx] = sp.copy(nodes = kept)
        return out
    }

    /**
     * Rounds EVERY sharp corner anchor of all subpaths using VectorCraft's Live Corners factor (0..1).
     */
    fun roundAllCorners(
        subpaths: List<EditableSubpath>,
        factor: Float
    ): List<EditableSubpath> {
        val f = factor.coerceIn(0f, 1f)
        if (f <= 0f) return subpaths
        var current = subpaths
        for (spIdx in current.indices) {
            val sp = current[spIdx]
            if (sp.nodes.size < 3) continue
            // Round backwards so inserted nodes don't shift unvisited lower indices
            for (i in sp.nodes.size - 1 downTo 0) {
                val res = VectorPathNodeEditor.roundNodeCorner(current, spIdx, i, f)
                current = res.first
            }
        }
        return current
    }

    /**
     * Converts a subpath stroke centerline into a closed filled polygon ring (**Outline Stroke**).
     */
    fun outlineStrokeToSubpaths(
        subpaths: List<EditableSubpath>,
        strokeWidth: Float
    ): List<EditableSubpath> {
        val half = max(0.5f, strokeWidth * 0.5f)
        val result = ArrayList<EditableSubpath>()
        for (sp in subpaths) {
            val n = sp.nodes.size
            if (n < 2) continue
            val left = ArrayList<EditableNode>(n)
            val right = ArrayList<EditableNode>(n)
            for (i in 0 until n) {
                val prev = sp.nodes[if (i == 0) if (sp.closed) n - 1 else 0 else i - 1]
                val cur = sp.nodes[i]
                val next = sp.nodes[if (i == n - 1) if (sp.closed) 0 else n - 1 else i + 1]
                var dx = next.x - prev.x
                var dy = next.y - prev.y
                val len = hypot(dx, dy)
                if (len < 1e-4f) {
                    dx = 1f
                    dy = 0f
                } else {
                    dx /= len
                    dy /= len
                }
                val nx = -dy * half
                val ny = dx * half
                left.add(EditableNode(cur.x + nx, cur.y + ny))
                right.add(EditableNode(cur.x - nx, cur.y - ny))
            }
            if (sp.closed) {
                result.add(EditableSubpath(left, closed = true))
                result.add(EditableSubpath(right.asReversed(), closed = true))
            } else {
                val ring = ArrayList<EditableNode>(left.size + right.size)
                ring.addAll(left)
                ring.addAll(right.asReversed())
                result.add(EditableSubpath(ring, closed = true))
            }
        }
        return result.ifEmpty { subpaths }
    }

    /**
     * Knife / Line Cut: slices closed subpaths straight along a line segment from (x1,y1) to (x2,y2)
     * using Sutherland-Hodgman half-plane clipping, producing two clean editable halves.
     */
    fun sliceSubpathsWithLine(
        subpaths: List<EditableSubpath>,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float
    ): List<EditableSubpath> {
        val dx = x2 - x1
        val dy = y2 - y1
        if (hypot(dx, dy) < 1e-3f) return subpaths

        val out = ArrayList<EditableSubpath>()
        for (sp in subpaths) {
            if (!sp.closed || sp.nodes.size < 3) {
                out.add(sp)
                continue
            }
            val pos = clipPolygonHalfPlane(sp.nodes, x1, y1, dx, dy, keepPositive = true)
            val neg = clipPolygonHalfPlane(sp.nodes, x1, y1, dx, dy, keepPositive = false)
            if (pos.size >= 3 && neg.size >= 3) {
                out.add(EditableSubpath(pos, closed = true))
                out.add(EditableSubpath(neg, closed = true))
            } else {
                out.add(sp)
            }
        }
        return out
    }

    /**
     * Applies affine Shear (Skew) around the subpaths' bounding-box center.
     */
    fun shearSubpaths(
        subpaths: List<EditableSubpath>,
        shearX: Float,
        shearY: Float
    ): List<EditableSubpath> {
        val (cx, cy) = computeCenter(subpaths) ?: return subpaths
        return transformAllPoints(subpaths) { x, y ->
            val rx = x - cx
            val ry = y - cy
            Pair(cx + rx + shearX * ry, cy + ry + shearY * rx)
        }
    }

    /**
     * Reflects (flips) all subpaths horizontally or vertically around their bounding-box center.
     */
    fun reflectSubpaths(
        subpaths: List<EditableSubpath>,
        horizontal: Boolean
    ): List<EditableSubpath> {
        val (cx, cy) = computeCenter(subpaths) ?: return subpaths
        return transformAllPoints(subpaths) { x, y ->
            if (horizontal) Pair(cx * 2f - x, y) else Pair(x, cy * 2f - y)
        }
    }

    /**
     * Scales all subpaths from their bounding-box center.
     */
    fun scaleSubpathsFromCenter(
        subpaths: List<EditableSubpath>,
        scaleX: Float,
        scaleY: Float
    ): List<EditableSubpath> {
        val (cx, cy) = computeCenter(subpaths) ?: return subpaths
        return transformAllPoints(subpaths) { x, y ->
            Pair(cx + (x - cx) * scaleX, cy + (y - cy) * scaleY)
        }
    }

    /**
     * Deterministic Liquify deformation adapted from VectorCraft tools/src/distort/liquify.rs.
     * Supports Warp, Twirl, Pucker, Bloat, Scallop, Crystallize, and Wrinkle around (cx, cy).
     */
    fun applyLiquify(
        subpaths: List<EditableSubpath>,
        cx: Float,
        cy: Float,
        radius: Float,
        intensity: Float,
        mode: LiquifyMode,
        dragDx: Float = 0f,
        dragDy: Float = 0f
    ): List<EditableSubpath> {
        val r = max(1f, radius)
        val strength = intensity.coerceIn(-2f, 2f)
        if (abs(strength) < 1e-4f) return subpaths

        return transformAllPoints(subpaths) { x, y ->
            val dx = x - cx
            val dy = y - cy
            val dist = hypot(dx, dy)
            if (dist >= r || dist < 1e-4f) {
                Pair(x, y)
            } else {
                val t = 1f - dist / r
                val falloff = t * t * (3f - 2f * t) // smoothstep falloff
                when (mode) {
                    LiquifyMode.WARP -> Pair(
                        x + dragDx * falloff * strength,
                        y + dragDy * falloff * strength
                    )
                    LiquifyMode.TWIRL -> {
                        val angle = falloff * strength * (PI.toFloat() * 0.75f)
                        val ca = cos(angle)
                        val sa = sin(angle)
                        Pair(cx + dx * ca - dy * sa, cy + dx * sa + dy * ca)
                    }
                    LiquifyMode.PUCKER -> {
                        val scale = (1f - falloff * strength * 0.55f).coerceIn(0.1f, 2.5f)
                        Pair(cx + dx * scale, cy + dy * scale)
                    }
                    LiquifyMode.BLOAT -> {
                        val scale = (1f + falloff * strength * 0.55f).coerceIn(0.1f, 3.0f)
                        Pair(cx + dx * scale, cy + dy * scale)
                    }
                    LiquifyMode.SCALLOP -> {
                        val theta = atan2(dy, dx)
                        val wave = sin(theta * 8f) * 0.22f * falloff * strength
                        val s = 1f + wave
                        Pair(cx + dx * s, cy + dy * s)
                    }
                    LiquifyMode.CRYSTALLIZE -> {
                        val theta = atan2(dy, dx)
                        val spike = abs(cos(theta * 6f)) * 0.32f * falloff * strength
                        val s = 1f + spike
                        Pair(cx + dx * s, cy + dy * s)
                    }
                    LiquifyMode.WRINKLE -> {
                        val theta = atan2(dy, dx)
                        val jitter = sin(theta * 14f + dist * 0.08f) * 0.14f * falloff * strength
                        val nx = -dy / dist
                        val ny = dx / dist
                        Pair(x + nx * r * jitter, y + ny * r * jitter)
                    }
                }
            }
        }
    }

    // --- Parametric Vector Primitives (adapted from VectorCraft tools/src/shape.rs) ---

    fun createArcSubpath(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        startDeg: Float,
        sweepDeg: Float,
        segments: Int = 24
    ): EditableSubpath {
        val segs = segments.coerceIn(4, 96)
        val nodes = ArrayList<EditableNode>(segs + 1)
        for (i in 0..segs) {
            val a = ((startDeg + sweepDeg * (i.toFloat() / segs)) * PI / 180.0).toFloat()
            nodes.add(EditableNode(cx + cos(a) * rx, cy + sin(a) * ry))
        }
        return EditableSubpath(nodes, closed = false)
    }

    fun createSpiralSubpath(
        cx: Float,
        cy: Float,
        maxRadius: Float,
        turns: Float = 3f,
        stepsPerTurn: Int = 20
    ): EditableSubpath {
        val total = max(8, (turns * stepsPerTurn).roundToInt())
        val nodes = ArrayList<EditableNode>(total + 1)
        for (i in 0..total) {
            val frac = i.toFloat() / total
            val angle = frac * turns * (2f * PI.toFloat())
            val rad = maxRadius * frac
            nodes.add(EditableNode(cx + cos(angle) * rad, cy + sin(angle) * rad))
        }
        return EditableSubpath(nodes, closed = false)
    }

    fun createPolygonSubpath(
        cx: Float,
        cy: Float,
        radius: Float,
        sides: Int = 6,
        rotationDeg: Float = -90f
    ): EditableSubpath {
        val s = sides.coerceIn(3, 64)
        val nodes = ArrayList<EditableNode>(s)
        for (i in 0 until s) {
            val a = ((rotationDeg + 360f * i / s) * PI / 180.0).toFloat()
            nodes.add(EditableNode(cx + cos(a) * radius, cy + sin(a) * radius))
        }
        return EditableSubpath(nodes, closed = true)
    }

    fun createStarSubpath(
        cx: Float,
        cy: Float,
        outerRadius: Float,
        innerRadius: Float,
        points: Int = 5,
        rotationDeg: Float = -90f
    ): EditableSubpath {
        val p = points.coerceIn(3, 48)
        val total = p * 2
        val nodes = ArrayList<EditableNode>(total)
        for (i in 0 until total) {
            val r = if (i % 2 == 0) outerRadius else innerRadius
            val a = ((rotationDeg + 360f * i / total) * PI / 180.0).toFloat()
            nodes.add(EditableNode(cx + cos(a) * r, cy + sin(a) * r))
        }
        return EditableSubpath(nodes, closed = true)
    }

    fun createGridSubpaths(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        cols: Int,
        rows: Int
    ): List<EditableSubpath> {
        val c = cols.coerceIn(1, 32)
        val r = rows.coerceIn(1, 32)
        val out = ArrayList<EditableSubpath>(c + r + 2)
        for (i in 0..c) {
            val lx = x + width * (i.toFloat() / c)
            out.add(EditableSubpath(listOf(EditableNode(lx, y), EditableNode(lx, y + height)), closed = false))
        }
        for (j in 0..r) {
            val ly = y + height * (j.toFloat() / r)
            out.add(EditableSubpath(listOf(EditableNode(x, ly), EditableNode(x + width, ly)), closed = false))
        }
        return out
    }

    // --- Internal math helpers ---

    private fun computeCenter(subpaths: List<EditableSubpath>): Pair<Float, Float>? {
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
        if (!found) return null
        return Pair((minX + maxX) * 0.5f, (minY + maxY) * 0.5f)
    }

    private inline fun transformAllPoints(
        subpaths: List<EditableSubpath>,
        fn: (Float, Float) -> Pair<Float, Float>
    ): List<EditableSubpath> {
        return subpaths.map { sp ->
            sp.copy(
                nodes = sp.nodes.map { n ->
                    val (nx, ny) = fn(n.x, n.y)
                    val (ix, iy) = fn(n.ctrlInX, n.ctrlInY)
                    val (ox, oy) = fn(n.ctrlOutX, n.ctrlOutY)
                    EditableNode(nx, ny, ix, iy, ox, oy)
                }
            )
        }
    }

    private fun pointToSegmentDist(
        px: Float,
        py: Float,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float
    ): Float {
        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-6f) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0f, 1f)
        val projX = ax + t * dx
        val projY = ay + t * dy
        return hypot(px - projX, py - projY)
    }

    private fun clipPolygonHalfPlane(
        nodes: List<EditableNode>,
        lx: Float,
        ly: Float,
        ldx: Float,
        ldy: Float,
        keepPositive: Boolean
    ): List<EditableNode> {
        val result = ArrayList<EditableNode>()
        val n = nodes.size
        fun side(p: EditableNode): Float {
            val cross = ldx * (p.y - ly) - ldy * (p.x - lx)
            return if (keepPositive) cross else -cross
        }
        for (i in 0 until n) {
            val cur = nodes[i]
            val prev = nodes[(i + n - 1) % n]
            val sc = side(cur)
            val sp = side(prev)
            if (sc >= 0f) {
                if (sp < 0f) {
                    val t = sp / (sp - sc)
                    result.add(EditableNode(prev.x + t * (cur.x - prev.x), prev.y + t * (cur.y - prev.y)))
                }
                result.add(EditableNode(cur.x, cur.y))
            } else if (sp >= 0f) {
                val t = sp / (sp - sc)
                result.add(EditableNode(prev.x + t * (cur.x - prev.x), prev.y + t * (cur.y - prev.y)))
            }
        }
        return result
    }
}
