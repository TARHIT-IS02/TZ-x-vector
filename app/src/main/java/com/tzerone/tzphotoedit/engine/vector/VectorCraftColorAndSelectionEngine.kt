package com.tzerone.tzphotoedit.engine

import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableNode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor.EditableSubpath
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure-Kotlin color harmony, WCAG contrast, lasso selection & symbolism scatter engine
 * adapted from VectorCraft (Rust):
 * - color/src/harmony.rs (Complementary, Analogous, Triadic, Split-Comp, Tetradic, Monochromatic)
 * - color/src/wcag.rs (Relative luminance & WCAG contrast ratio)
 * - tools/src/addons/enclosing_lasso.rs & polygonal_lasso.rs (Point-in-polygon lasso hit test)
 * - tools/src/symbolism.rs (Deterministic scatter / sprayer transforms)
 */
object VectorCraftColorAndSelectionEngine {

    enum class HarmonyRule(val label: String) {
        COMPLEMENTARY("Comp"),
        ANALOGOUS("Analog"),
        TRIADIC("Triad"),
        SPLIT_COMP("Split"),
        MONOCHROME("Mono")
    }

    data class ScatterTransform(
        val dx: Float,
        val dy: Float,
        val scale: Float,
        val rotationDeg: Float
    )

    private fun rgbToHsl(argb: Int): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val l = (maxC + minC) * 0.5f
        val d = maxC - minC
        if (d < 1e-5f) return floatArrayOf(0f, 0f, l)
        val s = if (l > 0.5f) d / (2f - maxC - minC) else d / (maxC + minC)
        val h = when (maxC) {
            r -> ((g - b) / d + (if (g < b) 6f else 0f)) * 60f
            g -> ((b - r) / d + 2f) * 60f
            else -> ((r - g) / d + 4f) * 60f
        }
        return floatArrayOf(h, s, l)
    }

    private fun hslToArgb(hRaw: Float, sRaw: Float, lRaw: Float, alpha: Int = 255): Int {
        var h = hRaw % 360f
        if (h < 0f) h += 360f
        val s = sRaw.coerceIn(0f, 1f)
        val l = lRaw.coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c * 0.5f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val a = alpha.coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Generates a list of harmonious ARGB colors from [baseArgb]. */
    fun generateHarmonyPalette(baseArgb: Int, rule: HarmonyRule): List<Int> {
        val alpha = (baseArgb ushr 24) and 0xFF
        val hsl = rgbToHsl(baseArgb)
        val h = hsl[0]
        val s = hsl[1]
        val l = hsl[2]
        return when (rule) {
            HarmonyRule.COMPLEMENTARY -> listOf(
                baseArgb,
                hslToArgb(h + 180f, s, l, alpha)
            )
            HarmonyRule.ANALOGOUS -> listOf(
                hslToArgb(h - 30f, s, l, alpha),
                baseArgb,
                hslToArgb(h + 30f, s, l, alpha)
            )
            HarmonyRule.TRIADIC -> listOf(
                baseArgb,
                hslToArgb(h + 120f, s, l, alpha),
                hslToArgb(h + 240f, s, l, alpha)
            )
            HarmonyRule.SPLIT_COMP -> listOf(
                baseArgb,
                hslToArgb(h + 150f, s, l, alpha),
                hslToArgb(h + 210f, s, l, alpha)
            )
            HarmonyRule.MONOCHROME -> listOf(
                hslToArgb(h, s, (l - 0.25f).coerceIn(0.08f, 0.92f), alpha),
                baseArgb,
                hslToArgb(h, s, (l + 0.22f).coerceIn(0.08f, 0.92f), alpha),
                hslToArgb(h, (s * 0.6f), (l + 0.35f).coerceIn(0.08f, 0.95f), alpha)
            )
        }
    }

    /** Computes WCAG 2.1 relative luminance (0..1) for an ARGB color. */
    fun relativeLuminance(argb: Int): Double {
        fun lin(ch: Int): Double {
            val s = ch / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = lin((argb shr 16) and 0xFF)
        val g = lin((argb shr 8) and 0xFF)
        val b = lin(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** Computes WCAG contrast ratio (1.0 .. 21.0) between two colors. */
    fun wcagContrastRatio(c1: Int, c2: Int): Double {
        val l1 = relativeLuminance(c1)
        val l2 = relativeLuminance(c2)
        val bright = max(l1, l2)
        val dark = min(l1, l2)
        return (bright + 0.05) / (dark + 0.05)
    }

    /** Ray-casting point-in-polygon check used by Enclosing & Polygonal Lasso tools. */
    fun isPointInPolygon(px: Float, py: Float, polygon: List<Pair<Float, Float>>): Boolean {
        if (polygon.size < 3) return false
        var inside = false
        var j = polygon.lastIndex
        for (i in polygon.indices) {
            val (xi, yi) = polygon[i]
            val (xj, yj) = polygon[j]
            val intersect = ((yi > py) != (yj > py)) &&
                (px < (xj - xi) * (py - yi) / ((yj - yi).let { if (abs(it) < 1e-6f) 1e-6f else it }) + xi)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    /** Returns indices of nodes inside [lassoPolygon] for a given subpath. */
    fun selectNodesInLasso(sp: EditableSubpath, lassoPolygon: List<Pair<Float, Float>>): List<Int> {
        return sp.nodes.mapIndexedNotNull { idx, nd ->
            if (isPointInPolygon(nd.x, nd.y, lassoPolygon)) idx else null
        }
    }

    /** Deterministic Symbolism Scatter generator producing organic offset/scale/rotation instances. */
    fun generateSymbolScatter(
        count: Int,
        spreadRadiusPx: Float,
        seed: Int = 42,
        scaleJitter: Float = 0.25f,
        rotateJitterDeg: Float = 35f
    ): List<ScatterTransform> {
        val rng = Random(seed)
        val n = count.coerceIn(1, 32)
        val out = ArrayList<ScatterTransform>(n)
        for (i in 0 until n) {
            val ang = rng.nextDouble(0.0, Math.PI * 2.0)
            val rad = spreadRadiusPx * kotlin.math.sqrt(rng.nextFloat())
            val dx = (cos(ang) * rad).toFloat()
            val dy = (sin(ang) * rad).toFloat()
            val sc = (1f + (rng.nextFloat() * 2f - 1f) * scaleJitter).coerceIn(0.35f, 2.2f)
            val rot = (rng.nextFloat() * 2f - 1f) * rotateJitterDeg
            out.add(ScatterTransform(dx, dy, sc, rot))
        }
        return out
    }
}
