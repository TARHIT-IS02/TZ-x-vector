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
import kotlin.math.sin

/**
 * Pure-Kotlin geometry inspection, precision path operations, and parametric generators
 * adapted from VectorCraft (Rust):
 * - tools/src/addons/measure_inspect.rs (length, area, centroid, anchor angle, curvature)
 * - tools/src/addons/contour.rs (concentric multi-ring contour generation)
 * - tools/src/addons/extend_path.rs (tangential open-path extension)
 * - tools/src/addons/slide_anchor.rs (topology-preserving anchor sliding)
 * - tools/src/three_point_arc.rs (exact circular arc through 3 points)
 * - tools/src/objects_on_path.rs (arc-length parametrized placement along curves)
 * - tools/src/dimension.rs (dimension callout lines & arrow ticks)
 * - tools/src/addons/box3d.rs (isometric 3-face 3D box generator)
 */
object VectorCraftMathAndMeasureEngine {

    data class PathInspection(
        val subpathCount: Int,
        val anchorCount: Int,
        val closedCount: Int,
        val totalLengthPx: Float,
        val enclosedAreaPx2: Float,
        val centroidX: Float,
        val centroidY: Float,
        val widthPx: Float,
        val heightPx: Float,
        val aspectRatio: Float
    )

    data class PathPlacement(
        val x: Float,
        val y: Float,
        val tangentAngleDeg: Float
    )

    /** Inspects vector subpaths and computes exact arc length, shoelace area, centroid & extents. */
    fun inspectSubpaths(subpaths: List<EditableSubpath>): PathInspection {
        if (subpaths.isEmpty()) {
            return PathInspection(0, 0, 0, 0f, 0f, 0f, 0f, 0f, 0f, 1f)
        }
        var anchors = 0
        var closed = 0
        var totalLen = 0f
        var totalArea = 0f
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var sumX = 0f
        var sumY = 0f

        for (sp in subpaths) {
            val n = sp.nodes.size
            anchors += n
            if (sp.closed) closed++
            if (n == 0) continue

            for (nd in sp.nodes) {
                sumX += nd.x
                sumY += nd.y
                if (nd.x < minX) minX = nd.x
                if (nd.y < minY) minY = nd.y
                if (nd.x > maxX) maxX = nd.x
                if (nd.y > maxY) maxY = nd.y
            }

            val segCount = if (sp.closed && n >= 2) n else max(0, n - 1)
            var signedArea2 = 0f
            for (i in 0 until segCount) {
                val a = sp.nodes[i]
                val b = sp.nodes[(i + 1) % n]
                totalLen += hypot(b.x - a.x, b.y - a.y)
                if (sp.closed && n >= 3) {
                    signedArea2 += (a.x * b.y - b.x * a.y)
                }
            }
            if (sp.closed && n >= 3) {
                totalArea += abs(signedArea2) * 0.5f
            }
        }

        val w = if (maxX >= minX) maxX - minX else 0f
        val h = if (maxY >= minY) maxY - minY else 0f
        val aspect = if (h > 1e-4f) w / h else 1f
        val cx = if (anchors > 0) sumX / anchors else 0f
        val cy = if (anchors > 0) sumY / anchors else 0f

        return PathInspection(
            subpathCount = subpaths.size,
            anchorCount = anchors,
            closedCount = closed,
            totalLengthPx = totalLen,
            enclosedAreaPx2 = totalArea,
            centroidX = cx,
            centroidY = cy,
            widthPx = w,
            heightPx = h,
            aspectRatio = aspect
        )
    }

    /** Generates multiple concentric contour rings offset by [stepDistancePx] outward or inward. */
    fun generateContourRings(
        subpaths: List<EditableSubpath>,
        ringCount: Int,
        stepDistancePx: Float,
        includeOriginal: Boolean = true
    ): List<EditableSubpath> {
        val count = ringCount.coerceIn(1, 20)
        val out = ArrayList<EditableSubpath>()
        if (includeOriginal) {
            out.addAll(subpaths)
        }
        for (i in 1..count) {
            val ring = VectorCraftAdvancedEngine.offsetSubpaths(subpaths, stepDistancePx * i)
            out.addAll(ring)
        }
        return out
    }

    /** Extends an open subpath at its start and/or end along its terminal tangent vector. */
    fun extendOpenPath(
        subpaths: List<EditableSubpath>,
        subpathIndex: Int,
        extendStartPx: Float,
        extendEndPx: Float
    ): List<EditableSubpath> {
        if (subpathIndex !in subpaths.indices) return subpaths
        val sp = subpaths[subpathIndex]
        if (sp.closed || sp.nodes.size < 2) return subpaths
        val nodes = sp.nodes.toMutableList()

        if (abs(extendStartPx) > 1e-3f) {
            val n0 = nodes[0]
            val n1 = nodes[1]
            val dx = n0.x - n1.x
            val dy = n0.y - n1.y
            val len = hypot(dx, dy).coerceAtLeast(1e-4f)
            nodes[0] = n0.copy(
                x = n0.x + (dx / len) * extendStartPx,
                y = n0.y + (dy / len) * extendStartPx
            )
        }
        if (abs(extendEndPx) > 1e-3f) {
            val last = nodes.lastIndex
            val ne = nodes[last]
            val np = nodes[last - 1]
            val dx = ne.x - np.x
            val dy = ne.y - np.y
            val len = hypot(dx, dy).coerceAtLeast(1e-4f)
            nodes[last] = ne.copy(
                x = ne.x + (dx / len) * extendEndPx,
                y = ne.y + (dy / len) * extendEndPx
            )
        }
        return subpaths.mapIndexed { idx, s -> if (idx == subpathIndex) s.copy(nodes = nodes) else s }
    }

    /**
     * Slides anchor [nodeIndex] along its adjacent edge toward prev (-1..0) or next (0..+1),
     * preserving path topology (adapted from VectorCraft slide_anchor.rs).
     */
    fun slideAnchorAlongPath(
        subpaths: List<EditableSubpath>,
        subpathIndex: Int,
        nodeIndex: Int,
        fraction: Float
    ): List<EditableSubpath> {
        if (subpathIndex !in subpaths.indices) return subpaths
        val sp = subpaths[subpathIndex]
        val n = sp.nodes.size
        if (n < 3 || nodeIndex !in 0 until n) return subpaths
        val t = fraction.coerceIn(-0.85f, 0.85f)
        if (abs(t) < 1e-4f) return subpaths

        val cur = sp.nodes[nodeIndex]
        val targetIdx = if (t < 0f) {
            if (nodeIndex == 0) if (sp.closed) n - 1 else return subpaths else nodeIndex - 1
        } else {
            if (nodeIndex == n - 1) if (sp.closed) 0 else return subpaths else nodeIndex + 1
        }
        val tgt = sp.nodes[targetIdx]
        val amt = abs(t)
        val nx = cur.x + (tgt.x - cur.x) * amt
        val ny = cur.y + (tgt.y - cur.y) * amt
        val moved = cur.copy(x = nx, y = ny, ctrlInX = nx, ctrlInY = ny, ctrlOutX = nx, ctrlOutY = ny)
        val nextNodes = sp.nodes.mapIndexed { idx, nd -> if (idx == nodeIndex) moved else nd }
        return subpaths.mapIndexed { idx, s -> if (idx == subpathIndex) s.copy(nodes = nextNodes) else s }
    }

    /** Computes an exact circular arc subpath passing through points A, B, and C. */
    fun createThreePointArc(
        ax: Float, ay: Float,
        bx: Float, by: Float,
        cx: Float, cy: Float,
        segments: Int = 24
    ): EditableSubpath {
        val d = 2f * (ax * (by - cy) + bx * (cy - ay) + cx * (ay - by))
        if (abs(d) < 1e-4f) {
            return EditableSubpath(listOf(EditableNode(ax, ay), EditableNode(bx, by), EditableNode(cx, cy)), closed = false)
        }
        val a2 = ax * ax + ay * ay
        val b2 = bx * bx + by * by
        val c2 = cx * cx + cy * cy
        val ux = (a2 * (by - cy) + b2 * (cy - ay) + c2 * (ay - by)) / d
        val uy = (a2 * (cx - bx) + b2 * (ax - cx) + c2 * (bx - ax)) / d
        val r = hypot(ax - ux, ay - uy)

        val angA = atan2(ay - uy, ax - ux)
        val angB = atan2(by - uy, bx - ux)
        val angC = atan2(cy - uy, cx - ux)

        fun normPos(rad: Float): Float {
            var v = rad % (2f * PI.toFloat())
            if (v < 0f) v += 2f * PI.toFloat()
            return v
        }

        val sA = normPos(angA)
        val dB = normPos(angB - sA)
        val dC = normPos(angC - sA)
        val sweep = if (dB <= dC) dC else -(2f * PI.toFloat() - dC)

        val segs = segments.coerceIn(6, 96)
        val nodes = ArrayList<EditableNode>(segs + 1)
        for (i in 0..segs) {
            val theta = angA + sweep * (i.toFloat() / segs)
            nodes.add(EditableNode(ux + r * cos(theta), uy + r * sin(theta)))
        }
        return EditableSubpath(nodes, closed = false)
    }

    /** Distributes [count] placements evenly by arc length along [subpath] with tangent angles. */
    fun distributeAlongPath(subpath: EditableSubpath, count: Int): List<PathPlacement> {
        val pts = subpath.nodes
        if (pts.size < 2 || count <= 0) return emptyList()
        val closed = subpath.closed
        val segCount = if (closed) pts.size else pts.size - 1
        val cumLen = FloatArray(segCount + 1)
        for (i in 0 until segCount) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            cumLen[i + 1] = cumLen[i] + hypot(b.x - a.x, b.y - a.y)
        }
        val total = cumLen[segCount]
        if (total < 1e-4f) return emptyList()

        val out = ArrayList<PathPlacement>(count)
        val denom = if (closed) count.toFloat() else max(1, count - 1).toFloat()
        for (k in 0 until count) {
            val targetDist = (k.toFloat() / denom) * total
            var seg = 0
            while (seg < segCount - 1 && cumLen[seg + 1] < targetDist) seg++
            val segStart = cumLen[seg]
            val segLen = (cumLen[seg + 1] - segStart).coerceAtLeast(1e-4f)
            val localT = ((targetDist - segStart) / segLen).coerceIn(0f, 1f)
            val a = pts[seg]
            val b = pts[(seg + 1) % pts.size]
            val x = a.x + (b.x - a.x) * localT
            val y = a.y + (b.y - a.y) * localT
            val deg = (atan2(b.y - a.y, b.x - a.x) * 180.0 / PI).toFloat()
            out.add(PathPlacement(x, y, deg))
        }
        return out
    }

    /** Generates a clean vector dimension callout (main line + two end ticks + arrowheads). */
    fun createDimensionSubpaths(
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        tickSize: Float = 16f
    ): List<EditableSubpath> {
        val dx = x2 - x1
        val dy = y2 - y1
        val len = hypot(dx, dy).coerceAtLeast(1e-4f)
        val ux = dx / len
        val uy = dy / len
        val nx = -uy
        val ny = ux
        val ht = tickSize * 0.5f
        val ah = tickSize * 0.7f
        val aw = tickSize * 0.35f

        val mainLine = EditableSubpath(listOf(EditableNode(x1, y1), EditableNode(x2, y2)), closed = false)
        val tickA = EditableSubpath(
            listOf(EditableNode(x1 - nx * ht, y1 - ny * ht), EditableNode(x1 + nx * ht, y1 + ny * ht)),
            closed = false
        )
        val tickB = EditableSubpath(
            listOf(EditableNode(x2 - nx * ht, y2 - ny * ht), EditableNode(x2 + nx * ht, y2 + ny * ht)),
            closed = false
        )
        val arrowA = EditableSubpath(
            listOf(
                EditableNode(x1 + ux * ah + nx * aw, y1 + uy * ah + ny * aw),
                EditableNode(x1, y1),
                EditableNode(x1 + ux * ah - nx * aw, y1 + uy * ah - ny * aw)
            ),
            closed = false
        )
        val arrowB = EditableSubpath(
            listOf(
                EditableNode(x2 - ux * ah + nx * aw, y2 - uy * ah + ny * aw),
                EditableNode(x2, y2),
                EditableNode(x2 - ux * ah - nx * aw, y2 - uy * ah - ny * aw)
            ),
            closed = false
        )
        return listOf(mainLine, tickA, tickB, arrowA, arrowB)
    }

    /** Builds a 3-face isometric 3D box (top, left, right editable closed subpaths). */
    fun createIsometricBoxSubpaths(
        cx: Float,
        cy: Float,
        radius: Float,
        heightFactor: Float = 0.9f
    ): List<EditableSubpath> {
        val r = radius.coerceAtLeast(10f)
        val dx = r * cos(PI / 6.0).toFloat()
        val dy = r * sin(PI / 6.0).toFloat()
        val h = r * heightFactor.coerceIn(0.3f, 2.0f)

        val topCenter = EditableNode(cx, cy - h * 0.5f)
        val topUp = EditableNode(cx, cy - h * 0.5f - dy * 2f)
        val topRight = EditableNode(cx + dx, cy - h * 0.5f - dy)
        val topLeft = EditableNode(cx - dx, cy - h * 0.5f - dy)
        val botCenter = EditableNode(cx, cy + h * 0.5f)
        val botRight = EditableNode(cx + dx, cy + h * 0.5f - dy)
        val botLeft = EditableNode(cx - dx, cy + h * 0.5f - dy)

        val topFace = EditableSubpath(listOf(topUp, topRight, topCenter, topLeft), closed = true)
        val leftFace = EditableSubpath(listOf(topLeft, topCenter, botCenter, botLeft), closed = true)
        val rightFace = EditableSubpath(listOf(topCenter, topRight, botRight, botCenter), closed = true)
        return listOf(topFace, leftFace, rightFace)
    }
}
