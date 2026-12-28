package com.tzerone.tzphotoedit.engine

import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableNode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableSubpath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * Pure-Kotlin distortion, freehand smoothing, variable-width stroke expansion,
 * and parametric shape generation engine adapted from VectorCraft (Rust):
 * - tools/src/distort/perspective.rs (Perspective plane tilt/warp)
 * - tools/src/distort/puppet.rs (Multi-pin Gaussian weighted Puppet Warp)
 * - tools/src/distort/width.rs & brush/ (Variable-width stroke expansion)
 * - freehand/ (Chaikin corner-cutting smooth & Douglas-Peucker simplification)
 * - tools/src/addons/parametric_shape.rs (Gear, Superellipse/Squircle, Starburst)
 */
object VectorCraftDistortAndMeshEngine {

    enum class PerspectiveTilt(val label: String) {
        LEFT("Tilt L"),
        RIGHT("Tilt R"),
        TOP("Tilt Top"),
        BOTTOM("Tilt Bot")
    }

    enum class WidthProfile(val label: String) {
        TAPER("Taper"),
        EYE("Eye"),
        WAVE("Wave"),
        FLARE("Flare")
    }

    data class PuppetPin(
        val anchorX: Float,
        val anchorY: Float,
        val targetX: Float,
        val targetY: Float,
        val radius: Float = 120f
    )

    /** Applies a smooth perspective foreshortening transform to all nodes. */
    fun applyPerspectiveTilt(
        subpaths: List<EditableSubpath>,
        tilt: PerspectiveTilt,
        strength: Float
    ): List<EditableSubpath> {
        val bb = VectorCraftAdvancedEngine.computeBounds(subpaths) ?: return subpaths
        val s = strength.coerceIn(-0.85f, 0.85f)
        if (abs(s) < 1e-4f || bb.width < 1e-3f || bb.height < 1e-3f) return subpaths

        fun warpPt(x: Float, y: Float): Pair<Float, Float> {
            val u = ((x - bb.minX) / bb.width).coerceIn(0f, 1f)
            val v = ((y - bb.minY) / bb.height).coerceIn(0f, 1f)
            return when (tilt) {
                PerspectiveTilt.LEFT -> {
                    val scaleY = 1f - s * (1f - u) * 0.55f
                    x to (bb.centerY + (y - bb.centerY) * scaleY)
                }
                PerspectiveTilt.RIGHT -> {
                    val scaleY = 1f - s * u * 0.55f
                    x to (bb.centerY + (y - bb.centerY) * scaleY)
                }
                PerspectiveTilt.TOP -> {
                    val scaleX = 1f - s * (1f - v) * 0.55f
                    (bb.centerX + (x - bb.centerX) * scaleX) to y
                }
                PerspectiveTilt.BOTTOM -> {
                    val scaleX = 1f - s * v * 0.55f
                    (bb.centerX + (x - bb.centerX) * scaleX) to y
                }
            }
        }

        return subpaths.map { sp ->
            sp.copy(
                nodes = sp.nodes.map { nd ->
                    val (nx, ny) = warpPt(nd.x, nd.y)
                    val ni = if (nd.inX != null && nd.inY != null) warpPt(nd.inX, nd.inY) else null
                    val no = if (nd.outX != null && nd.outY != null) warpPt(nd.outX, nd.outY) else null
                    nd.copy(x = nx, y = ny, inX = ni?.first, inY = ni?.second, outX = no?.first, outY = no?.second)
                }
            )
        }
    }

    /** Multi-pin Gaussian RBF puppet warp deformation. */
    fun applyPuppetWarp(
        subpaths: List<EditableSubpath>,
        pins: List<PuppetPin>
    ): List<EditableSubpath> {
        if (pins.isEmpty()) return subpaths
        fun deform(x: Float, y: Float): Pair<Float, Float> {
            var sumW = 0f
            var dx = 0f
            var dy = 0f
            for (p in pins) {
                val dist = hypot(x - p.anchorX, y - p.anchorY)
                val sig = p.radius.coerceAtLeast(10f)
                val w = exp(-(dist * dist) / (2f * sig * sig))
                sumW += w
                dx += (p.targetX - p.anchorX) * w
                dy += (p.targetY - p.anchorY) * w
            }
            if (sumW < 1e-5f) return x to y
            return (x + dx / max(1f, sumW)) to (y + dy / max(1f, sumW))
        }
        return subpaths.map { sp ->
            sp.copy(
                nodes = sp.nodes.map { nd ->
                    val (nx, ny) = deform(nd.x, nd.y)
                    nd.copy(x = nx, y = ny, inX = null, inY = null, outX = null, outY = null)
                }
            )
        }
    }

    /** Chaikin corner-cutting smoothing (pure Kotlin freehand refiner). */
    fun smoothSubpathChaikin(sp: EditableSubpath, iterations: Int = 1): EditableSubpath {
        var nodes = sp.nodes
        val iters = iterations.coerceIn(1, 4)
        for (it in 0 until iters) {
            val n = nodes.size
            if (n < 3) break
            val next = ArrayList<EditableNode>(n * 2)
            val segs = if (sp.closed) n else n - 1
            if (!sp.closed) next.add(nodes.first())
            for (i in 0 until segs) {
                val a = nodes[i]
                val b = nodes[(i + 1) % n]
                val qx = a.x * 0.75f + b.x * 0.25f
                val qy = a.y * 0.75f + b.y * 0.25f
                val rx = a.x * 0.25f + b.x * 0.75f
                val ry = a.y * 0.25f + b.y * 0.75f
                next.add(EditableNode(qx, qy))
                next.add(EditableNode(rx, ry))
            }
            if (!sp.closed) next.add(nodes.last())
            nodes = next
        }
        return sp.copy(nodes = nodes)
    }

    /** Ramer-Douglas-Peucker polyline simplification to reduce redundant anchors cleanly. */
    fun simplifyDouglasPeucker(nodes: List<EditableNode>, epsilonPx: Float): List<EditableNode> {
        if (nodes.size <= 2 || epsilonPx <= 0f) return nodes
        var maxDist = 0f
        var index = 0
        val start = nodes.first()
        val end = nodes.last()
        val dx = end.x - start.x
        val dy = end.y - start.y
        val segLen = hypot(dx, dy)

        for (i in 1 until nodes.lastIndex) {
            val p = nodes[i]
            val dist = if (segLen < 1e-5f) {
                hypot(p.x - start.x, p.y - start.y)
            } else {
                abs(dy * p.x - dx * p.y + end.x * start.y - end.y * start.x) / segLen
            }
            if (dist > maxDist) {
                maxDist = dist
                index = i
            }
        }
        return if (maxDist > epsilonPx) {
            val left = simplifyDouglasPeucker(nodes.subList(0, index + 1), epsilonPx)
            val right = simplifyDouglasPeucker(nodes.subList(index, nodes.size), epsilonPx)
            left.dropLast(1) + right
        } else {
            listOf(start, end)
        }
    }

    /** Evaluates normalized width factor (0..1) for a variable-width stroke profile at t in [0,1]. */
    fun evaluateWidthProfile(profile: WidthProfile, tRaw: Float): Float {
        val t = tRaw.coerceIn(0f, 1f)
        return when (profile) {
            WidthProfile.TAPER -> (1f - t).coerceIn(0.08f, 1f)
            WidthProfile.EYE -> sin(t * PI).toFloat().coerceIn(0.08f, 1f)
            WidthProfile.WAVE -> (0.55f + 0.45f * sin(t * 4f * PI).toFloat()).coerceIn(0.1f, 1f)
            WidthProfile.FLARE -> (0.25f + 0.75f * abs(2f * t - 1f)).coerceIn(0.15f, 1f)
        }
    }

    /** Expands a subpath centerline into a closed variable-width outline polygon. */
    fun expandVariableWidthStroke(
        sp: EditableSubpath,
        baseWidthPx: Float,
        profile: WidthProfile
    ): EditableSubpath {
        val pts = sp.nodes
        if (pts.size < 2) return sp
        val halfBase = (baseWidthPx * 0.5f).coerceAtLeast(1f)
        val leftSide = ArrayList<EditableNode>(pts.size)
        val rightSide = ArrayList<EditableNode>(pts.size)

        for (i in pts.indices) {
            val t = i.toFloat() / max(1, pts.lastIndex).toFloat()
            val hw = halfBase * evaluateWidthProfile(profile, t)
            val prev = pts[max(0, i - 1)]
            val next = pts[min(pts.lastIndex, i + 1)]
            val tx = next.x - prev.x
            val ty = next.y - prev.y
            val len = hypot(tx, ty).coerceAtLeast(1e-4f)
            val nx = -ty / len
            val ny = tx / len
            val cur = pts[i]
            leftSide.add(EditableNode(cur.x + nx * hw, cur.y + ny * hw))
            rightSide.add(EditableNode(cur.x - nx * hw, cur.y - ny * hw))
        }
        return EditableSubpath(leftSide + rightSide.reversed(), closed = true)
    }

    /** Generates a parametric vector Gear subpath. */
    fun createGearSubpath(
        cx: Float,
        cy: Float,
        outerRadius: Float,
        innerRadius: Float = outerRadius * 0.78f,
        teeth: Int = 10
    ): EditableSubpath {
        val t = teeth.coerceIn(4, 48)
        val steps = t * 4
        val nodes = ArrayList<EditableNode>(steps)
        for (i in 0 until steps) {
            val angle = (2.0 * PI * i / steps) - PI * 0.5
            val r = if ((i % 4) == 0 || (i % 4) == 1) outerRadius else innerRadius
            nodes.add(EditableNode(cx + (r * cos(angle)).toFloat(), cy + (r * sin(angle)).toFloat()))
        }
        return EditableSubpath(nodes, closed = true)
    }

    /** Generates a Superellipse / Squircle subpath with exponent [power] (2 = ellipse, 4 = squircle). */
    fun createSuperellipseSubpath(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        power: Float = 4f,
        segments: Int = 48
    ): EditableSubpath {
        val p = 2f / power.coerceIn(0.6f, 12f)
        val segs = segments.coerceIn(12, 128)
        val nodes = ArrayList<EditableNode>(segs)
        for (i in 0 until segs) {
            val theta = (2.0 * PI * i / segs).toFloat()
            val c = cos(theta)
            val s = sin(theta)
            val x = cx + sign(c) * abs(c).pow(p) * rx
            val y = cy + sign(s) * abs(s).pow(p) * ry
            nodes.add(EditableNode(x, y))
        }
        return EditableSubpath(nodes, closed = true)
    }
}
