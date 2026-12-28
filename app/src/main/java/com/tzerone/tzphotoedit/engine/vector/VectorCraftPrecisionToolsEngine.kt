package com.tzerone.tzphotoedit.engine

import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableNode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableSubpath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure-Kotlin precision vector, calligraphic brush, layout, OKLab color & extended chart engine
 * adapted from VectorCraft (Rust):
 * - brush/src/calli.rs (Calligraphic nib angle/roundness ribbon expansion)
 * - tools/src/nineslice.rs (9-slice layout grid subdivision)
 * - tools/src/connector.rs (Orthogonal elbow connector paths)
 * - tools/src/intertwine.rs (Gap-split weave helper)
 * - tools/src/guides/snap.rs (Grid & angle snapping math)
 * - graph/src/ (Line, Area, Radar/Spider, Donut vector charts)
 * - color/src/oklab.rs & recolor.rs (Perceptual OKLab color mixing & recolor utilities)
 */
object VectorCraftPrecisionToolsEngine {

    /** Expands an open/closed centerline subpath using a calligraphic nib (angle + roundness + diameter). */
    fun expandCalligraphicStroke(
        sp: EditableSubpath,
        diameterPx: Float,
        angleDeg: Float = 45f,
        roundness: Float = 0.28f
    ): EditableSubpath {
        val pts = sp.nodes
        if (pts.size < 2) return sp
        val rad = angleDeg * (PI.toFloat() / 180f)
        val major = (diameterPx * 0.5f).coerceAtLeast(2f)
        val minor = major * roundness.coerceIn(0.1f, 1f)
        val cosA = cos(rad)
        val sinA = sin(rad)
        val ox = cosA * major
        val oy = sinA * major + sinA * minor * 0.15f

        val leftSide = ArrayList<EditableNode>(pts.size)
        val rightSide = ArrayList<EditableNode>(pts.size)
        for (p in pts) {
            leftSide.add(EditableNode(p.x + ox, p.y + oy))
            rightSide.add(EditableNode(p.x - ox, p.y - oy))
        }
        return EditableSubpath(leftSide + rightSide.reversed(), closed = true)
    }

    /** Generates a 9-slice grid layout inside [x, y, width, height] with inset margins. */
    fun createNineSliceGridSubpaths(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        insetPct: Float = 0.25f
    ): List<EditableSubpath> {
        val p = insetPct.coerceIn(0.1f, 0.42f)
        val x1 = x + width * p
        val x2 = x + width * (1f - p)
        val y1 = y + height * p
        val y2 = y + height * (1f - p)
        val xs = floatArrayOf(x, x1, x2, x + width)
        val ys = floatArrayOf(y, y1, y2, y + height)
        val out = ArrayList<EditableSubpath>(9)
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                out.add(
                    EditableSubpath(
                        listOf(
                            EditableNode(xs[c], ys[r]),
                            EditableNode(xs[c + 1], ys[r]),
                            EditableNode(xs[c + 1], ys[r + 1]),
                            EditableNode(xs[c], ys[r + 1])
                        ),
                        closed = true
                    )
                )
            }
        }
        return out
    }

    /** Generates an orthogonal elbow connector between two points. */
    fun createOrthogonalConnector(
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        horizontalFirst: Boolean = true
    ): EditableSubpath {
        val midX = (x1 + x2) * 0.5f
        val midY = (y1 + y2) * 0.5f
        val nodes = if (horizontalFirst) {
            listOf(
                EditableNode(x1, y1),
                EditableNode(midX, y1),
                EditableNode(midX, y2),
                EditableNode(x2, y2)
            )
        } else {
            listOf(
                EditableNode(x1, y1),
                EditableNode(x1, midY),
                EditableNode(x2, midY),
                EditableNode(x2, y2)
            )
        }
        return EditableSubpath(nodes, closed = false)
    }

    /** Generates a tangent/inscribed circle subpath centered between two endpoints. */
    fun createTangentCircleSubpath(
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        segments: Int = 36
    ): EditableSubpath {
        val cx = (x1 + x2) * 0.5f
        val cy = (y1 + y2) * 0.5f
        val r = (hypot(x2 - x1, y2 - y1) * 0.5f).coerceAtLeast(8f)
        val segs = segments.coerceIn(12, 96)
        val nodes = (0 until segs).map { i ->
            val a = 2.0 * PI * i / segs
            EditableNode(cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat())
        }
        return EditableSubpath(nodes, closed = true)
    }

    /** Snaps all nodes in [subpaths] cleanly to a uniform pixel grid spacing. */
    fun snapSubpathsToGrid(
        subpaths: List<EditableSubpath>,
        gridSizePx: Float
    ): List<EditableSubpath> {
        val g = gridSizePx.coerceAtLeast(1f)
        fun snap(v: Float): Float = ((v / g).roundToInt()) * g
        return subpaths.map { sp ->
            sp.copy(
                nodes = sp.nodes.map { nd ->
                    nd.copy(
                        x = snap(nd.x),
                        y = snap(nd.y),
                        ctrlInX = snap(nd.ctrlInX),
                        ctrlInY = snap(nd.ctrlInY),
                        ctrlOutX = snap(nd.ctrlOutX),
                        ctrlOutY = snap(nd.ctrlOutY)
                    )
                }
            )
        }
    }

    /** Splits a closed subpath into two interleaved segments with a weave gap (Intertwine helper). */
    fun splitForWeaveGap(sp: EditableSubpath, gapFraction: Float = 0.08f): List<EditableSubpath> {
        val n = sp.nodes.size
        if (n < 4) return listOf(sp)
        val half = n / 2
        val trim = max(1, (n * gapFraction.coerceIn(0.02f, 0.2f)).roundToInt())
        val partA = sp.nodes.subList(0, max(2, half - trim + 1))
        val partB = sp.nodes.subList(min(n - 2, half), n)
        return listOf(
            EditableSubpath(partA, closed = false),
            EditableSubpath(partB, closed = false)
        )
    }

    // --- Extended Vector Charts (Line, Area, Radar/Spider, Donut) ---

    fun createLineChartSubpath(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        values: List<Float> = listOf(0.25f, 0.72f, 0.45f, 0.90f, 0.62f, 0.85f)
    ): EditableSubpath {
        if (values.size < 2) return EditableSubpath(emptyList(), closed = false)
        val maxV = values.maxOrNull()?.coerceAtLeast(1e-3f) ?: 1f
        val nodes = values.mapIndexed { idx, v ->
            val px = x + width * (idx.toFloat() / (values.size - 1))
            val py = y + height - (v / maxV).coerceIn(0f, 1f) * height
            EditableNode(px, py)
        }
        return EditableSubpath(nodes, closed = false)
    }

    fun createAreaChartSubpath(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        values: List<Float> = listOf(0.25f, 0.72f, 0.45f, 0.90f, 0.62f, 0.85f)
    ): EditableSubpath {
        val line = createLineChartSubpath(x, y, width, height, values)
        if (line.nodes.size < 2) return line
        val baseRight = EditableNode(x + width, y + height)
        val baseLeft = EditableNode(x, y + height)
        return EditableSubpath(line.nodes + listOf(baseRight, baseLeft), closed = true)
    }

    fun createRadarChartSubpath(
        cx: Float,
        cy: Float,
        radius: Float,
        values: List<Float> = listOf(0.85f, 0.60f, 0.92f, 0.55f, 0.78f, 0.68f)
    ): EditableSubpath {
        val n = values.size.coerceAtLeast(3)
        val maxV = values.maxOrNull()?.coerceAtLeast(1e-3f) ?: 1f
        val nodes = (0 until n).map { i ->
            val v = (values[i % values.size] / maxV).coerceIn(0.1f, 1f)
            val ang = (2.0 * PI * i / n) - PI * 0.5
            val r = radius * v
            EditableNode(cx + (r * cos(ang)).toFloat(), cy + (r * sin(ang)).toFloat())
        }
        return EditableSubpath(nodes, closed = true)
    }

    fun createDonutChartSubpaths(
        cx: Float,
        cy: Float,
        outerRadius: Float,
        innerRadius: Float = outerRadius * 0.55f,
        segments: Int = 36
    ): List<EditableSubpath> {
        val segs = segments.coerceIn(12, 96)
        val outer = (0 until segs).map { i ->
            val a = 2.0 * PI * i / segs
            EditableNode(cx + (outerRadius * cos(a)).toFloat(), cy + (outerRadius * sin(a)).toFloat())
        }
        val inner = (segs - 1 downTo 0).map { i ->
            val a = 2.0 * PI * i / segs
            EditableNode(cx + (innerRadius * cos(a)).toFloat(), cy + (innerRadius * sin(a)).toFloat())
        }
        return listOf(EditableSubpath(outer, closed = true), EditableSubpath(inner, closed = true))
    }

    // --- OKLab Perceptual Color Math & Recolor Artwork ---

    private fun srgbToLinear(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()

    private fun linearToSrgb(c: Float): Float {
        val clamped = c.coerceIn(0f, 1f)
        return if (clamped <= 0.0031308f) clamped * 12.92f else (1.055 * Math.pow(clamped.toDouble(), 1.0 / 2.4) - 0.055).toFloat()
    }

    fun argbToOklab(argb: Int): FloatArray {
        val r = srgbToLinear(((argb shr 16) and 0xFF) / 255f)
        val g = srgbToLinear(((argb shr 8) and 0xFF) / 255f)
        val b = srgbToLinear((argb and 0xFF) / 255f)
        val l = 0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b
        val m = 0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b
        val s = 0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b
        val l_ = cbrt(l)
        val m_ = cbrt(m)
        val s_ = cbrt(s)
        return floatArrayOf(
            0.2104542553f * l_ + 0.7936177850f * m_ - 0.0040720468f * s_,
            1.9779984951f * l_ - 2.4285922050f * m_ + 0.4505937099f * s_,
            0.0259040371f * l_ + 0.7827717662f * m_ - 0.8086757660f * s_
        )
    }

    fun oklabToArgb(L: Float, a: Float, b: Float, alpha: Int = 255): Int {
        val l_ = L + 0.3963377774f * a + 0.2158037573f * b
        val m_ = L - 0.1055613458f * a - 0.0638541728f * b
        val s_ = L - 0.0894841775f * a - 1.2914855480f * b
        val l = l_ * l_ * l_
        val m = m_ * m_ * m_
        val s = s_ * s_ * s_
        val r = linearToSrgb(+4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s)
        val g = linearToSrgb(-1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s)
        val bl = linearToSrgb(-0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s)
        return (alpha.coerceIn(0, 255) shl 24) or
            (((r * 255f).roundToInt().coerceIn(0, 255)) shl 16) or
            (((g * 255f).roundToInt().coerceIn(0, 255)) shl 8) or
            ((bl * 255f).roundToInt().coerceIn(0, 255))
    }

    /** Perceptually uniform color mix in OKLab space (superior to linear sRGB mixing). */
    fun mixOklab(c1: Int, c2: Int, tRaw: Float): Int {
        val t = tRaw.coerceIn(0f, 1f)
        val a1 = (c1 ushr 24) and 0xFF
        val a2 = (c2 ushr 24) and 0xFF
        val lab1 = argbToOklab(c1)
        val lab2 = argbToOklab(c2)
        return oklabToArgb(
            lab1[0] + (lab2[0] - lab1[0]) * t,
            lab1[1] + (lab2[1] - lab1[1]) * t,
            lab1[2] + (lab2[2] - lab1[2]) * t,
            (a1 + (a2 - a1) * t).roundToInt()
        )
    }

    enum class RecolorMode(val label: String) {
        INVERT("Invert"),
        GRAYSCALE("Gray"),
        SEPIA("Sepia"),
        BOOST_SAT("Vibrant")
    }

    fun applyRecolor(argb: Int, mode: RecolorMode): Int {
        val a = (argb ushr 24) and 0xFF
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return when (mode) {
            RecolorMode.INVERT -> (a shl 24) or ((255 - r) shl 16) or ((255 - g) shl 8) or (255 - b)
            RecolorMode.GRAYSCALE -> {
                val y = (0.299f * r + 0.587f * g + 0.114f * b).roundToInt().coerceIn(0, 255)
                (a shl 24) or (y shl 16) or (y shl 8) or y
            }
            RecolorMode.SEPIA -> {
                val sr = (r * 0.393f + g * 0.769f + b * 0.189f).roundToInt().coerceIn(0, 255)
                val sg = (r * 0.349f + g * 0.686f + b * 0.168f).roundToInt().coerceIn(0, 255)
                val sb = (r * 0.272f + g * 0.534f + b * 0.131f).roundToInt().coerceIn(0, 255)
                (a shl 24) or (sr shl 16) or (sg shl 8) or sb
            }
            RecolorMode.BOOST_SAT -> {
                val lab = argbToOklab(argb)
                oklabToArgb(lab[0], (lab[1] * 1.45f).coerceIn(-0.4f, 0.4f), (lab[2] * 1.45f).coerceIn(-0.4f, 0.4f), a)
            }
        }
    }
}
