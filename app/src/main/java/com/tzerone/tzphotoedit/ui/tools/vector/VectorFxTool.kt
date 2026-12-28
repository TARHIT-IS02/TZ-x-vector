package com.tzerone.tzphotoedit.ui.tools

import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import com.tzerone.tzphotoedit.R
import com.tzerone.tzphotoedit.engine.VectorCraftPathEngine
import com.tzerone.tzphotoedit.engine.VectorCraftPathEngine.LiquifyMode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor
import com.tzerone.tzphotoedit.model.BoundedShapeLabel
import com.tzerone.tzphotoedit.model.CanvasLayer
import com.tzerone.tzphotoedit.model.ShapeLayer
import kotlin.math.max
import kotlin.math.min

/**
 * VectorCraft-inspired Vector FX, Transform (Shear / Reflect), Knife Cut,
 * Liquify Distortion (Twirl, Pucker, Bloat, Scallop, Crystallize, Wrinkle),
 * and Parametric Primitive Generator (Polygon, Star, Spiral, Arc, Grid).
 */
internal fun ToolPanelHost.buildVectorFxToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val shape = sel as? ShapeLayer ?: run {
        Toast.makeText(context, "Select a shape layer first", Toast.LENGTH_SHORT).show()
        return true
    }

    var baseSubpaths = try {
        VectorPathNodeEditor.extractSubpaths(shape)
    } catch (_: Throwable) {
        emptyList()
    }
    var activeLiquify: LiquifyMode = LiquifyMode.TWIRL
    var liquifyIntensity = 60
    var liquifyRadius = 90
    var shearX = 0
    var shearY = 0

    fun applySubpaths(nextSps: List<VectorPathNodeEditor.EditableSubpath>, msg: String? = null) {
        val cur = getSelectedLayer() as? ShapeLayer ?: return
        if (nextSps.isEmpty()) return
        try {
            val fillEo = cur.customVectorPath?.fillEvenOdd ?: false
            val updated = VectorPathNodeEditor.applySubpathsAndRecomputeBounds(cur, nextSps, fillEvenOdd = fillEo)
            updateSelectedLayerLive(updated)
            if (!msg.isNullOrBlank()) {
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        } catch (t: Throwable) {
            Toast.makeText(context, t.message ?: "Vector operation failed", Toast.LENGTH_SHORT).show()
        }
    }

    fun applyCurrentLiquify() {
        val cur = getSelectedLayer() as? ShapeLayer ?: return
        if (baseSubpaths.isEmpty()) return
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (sp in baseSubpaths) {
            for (n in sp.nodes) {
                if (n.x < minX) minX = n.x
                if (n.y < minY) minY = n.y
                if (n.x > maxX) maxX = n.x
                if (n.y > maxY) maxY = n.y
            }
        }
        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f
        val maxSpan = max(16f, max(maxX - minX, maxY - minY))
        val rad = maxSpan * (liquifyRadius / 100f).coerceIn(0.2f, 1.5f)
        val strength = liquifyIntensity / 100f
        val next = VectorCraftPathEngine.applyLiquify(
            subpaths = baseSubpaths,
            cx = cx,
            cy = cy,
            radius = rad,
            intensity = strength,
            mode = activeLiquify,
            dragDx = maxSpan * 0.18f,
            dragDy = 0f
        )
        val fillEo = cur.customVectorPath?.fillEvenOdd ?: false
        val cvp = VectorPathNodeEditor.subpathsToSerializedPath(next, fillEo)
        updateSelectedLayerLive(cur.copy(shapeLabel = BoundedShapeLabel.CUSTOM_PATH, customVectorPath = cvp))
    }

    buildPopupShell(
        body = body,
        centerVertically = false,
        onReset = {
            val orig = snapshotBeforeEdit?.layers?.firstOrNull { it.id == shape.id } as? ShapeLayer
            if (orig != null) {
                updateSelectedLayerLive(orig)
                baseSubpaths = try {
                    VectorPathNodeEditor.extractSubpaths(orig)
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            liquifyIntensity = 0
            shearX = 0
            shearY = 0
            refreshActiveTool()
        }
    ) { left ->
        val actionHs = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        bindScrollMemory("pills_vector_fx", actionHs)
        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(4))
        }

        lateinit var rebuildPills: () -> Unit
        rebuildPills = {
            actionRow.removeAllViews()
            // Liquify modes
            for (mode in LiquifyMode.values()) {
                actionRow.addView(
                    createProBoxyCard(
                        iconRes = R.drawable.ic_warp,
                        label = mode.label,
                        active = activeLiquify == mode,
                        widthDp = 76,
                        heightDp = 64
                    ) {
                        activeLiquify = mode
                        applyCurrentLiquify()
                        rebuildPills()
                    }
                )
            }
            // Reflect H / V
            actionRow.addView(
                createProBoxyCard(
                    iconRes = R.drawable.ic_flip_h,
                    label = "Reflect H",
                    active = false,
                    widthDp = 76,
                    heightDp = 64
                ) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val sps = VectorPathNodeEditor.extractSubpaths(cur)
                    val next = VectorCraftPathEngine.reflectSubpaths(sps, horizontal = true)
                    baseSubpaths = next
                    applySubpaths(next, "Reflected horizontally")
                }
            )
            actionRow.addView(
                createProBoxyCard(
                    iconRes = R.drawable.ic_flip_v,
                    label = "Reflect V",
                    active = false,
                    widthDp = 76,
                    heightDp = 64
                ) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val sps = VectorPathNodeEditor.extractSubpaths(cur)
                    val next = VectorCraftPathEngine.reflectSubpaths(sps, horizontal = false)
                    baseSubpaths = next
                    applySubpaths(next, "Reflected vertically")
                }
            )
            // Knife cuts
            actionRow.addView(
                createProBoxyCard(
                    iconRes = R.drawable.ic_cut_scissors,
                    label = "Knife H",
                    active = false,
                    widthDp = 74,
                    heightDp = 64
                ) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val sps = VectorPathNodeEditor.extractSubpaths(cur)
                    val cy = cur.y
                    val next = VectorCraftPathEngine.sliceSubpathsWithLine(sps, cur.x - cur.width, cy, cur.x + cur.width, cy)
                    baseSubpaths = next
                    applySubpaths(next, "Sliced horizontally")
                }
            )
            actionRow.addView(
                createProBoxyCard(
                    iconRes = R.drawable.ic_cut_scissors,
                    label = "Knife V",
                    active = false,
                    widthDp = 74,
                    heightDp = 64
                ) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val sps = VectorPathNodeEditor.extractSubpaths(cur)
                    val cx = cur.x
                    val next = VectorCraftPathEngine.sliceSubpathsWithLine(sps, cx, cur.y - cur.height, cx, cur.y + cur.height)
                    baseSubpaths = next
                    applySubpaths(next, "Sliced vertically")
                }
            )
            // Parametric vector primitives
            actionRow.addView(
                createProBoxyCard(
                    iconRes = R.drawable.ic_shaper_pentagon,
                    label = "Polygon",
                    active = false,
                    widthDp = 74,
                    heightDp = 64
                ) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(24f, min(cur.width, cur.height) * 0.45f)
                    val next = listOf(VectorCraftPathEngine.createPolygonSubpath(cur.x, cur.y, r, sides = 6))
                    baseSubpaths = next
                    applySubpaths(next, "Converted to Hexagon")
                }
            )
            actionRow.addView(
                createProBoxyCard(
                    iconRes = R.drawable.ic_mask_star,
                    label = "Star 5",
                    active = false,
                    widthDp = 70,
                    heightDp = 64
                ) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(24f, min(cur.width, cur.height) * 0.45f)
                    val next = listOf(VectorCraftPathEngine.createStarSubpath(cur.x, cur.y, r, r * 0.44f, points = 5))
                    baseSubpaths = next
                    applySubpaths(next, "Converted to 5-point Star")
                }
            )
            actionRow.addView(
                createProBoxyCard(
                    iconRes = R.drawable.ic_curve,
                    label = "Spiral",
                    active = false,
                    widthDp = 70,
                    heightDp = 64
                ) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(24f, min(cur.width, cur.height) * 0.45f)
                    val next = listOf(VectorCraftPathEngine.createSpiralSubpath(cur.x, cur.y, r, turns = 3f))
                    baseSubpaths = next
                    applySubpaths(next, "Converted to Spiral")
                }
            )
            actionRow.addView(
                createProBoxyCard(
                    iconRes = R.drawable.ic_grid,
                    label = "Grid 3x3",
                    active = false,
                    widthDp = 74,
                    heightDp = 64
                ) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val w = max(48f, cur.width)
                    val h = max(48f, cur.height)
                    val next = VectorCraftPathEngine.createGridSubpaths(cur.x - w * 0.5f, cur.y - h * 0.5f, w, h, 3, 3)
                    baseSubpaths = next
                    applySubpaths(next, "Converted to 3x3 Grid")
                }
            )
        }
        rebuildPills()
        actionHs.addView(actionRow)
        left.addView(actionHs)

        addTzPhotoEditSlider(
            left,
            "distort intensity",
            -100,
            100,
            liquifyIntensity,
            { "${it}%" }
        ) { v ->
            liquifyIntensity = v
            applyCurrentLiquify()
        }
        addTzPhotoEditSlider(
            left,
            "distort radius",
            20,
            150,
            liquifyRadius,
            { "${it}%" }
        ) { v ->
            liquifyRadius = v
            applyCurrentLiquify()
        }
        addTzPhotoEditSlider(
            left,
            "shear X (skew)",
            -60,
            60,
            shearX,
            { "${it}%" }
        ) { v ->
            shearX = v
            val cur = getSelectedLayer() as? ShapeLayer ?: return@addTzPhotoEditSlider
            val next = VectorCraftPathEngine.shearSubpaths(baseSubpaths, shearX / 100f, shearY / 100f)
            val fillEo = cur.customVectorPath?.fillEvenOdd ?: false
            val cvp = VectorPathNodeEditor.subpathsToSerializedPath(next, fillEo)
            updateSelectedLayerLive(cur.copy(shapeLabel = BoundedShapeLabel.CUSTOM_PATH, customVectorPath = cvp))
        }
        addTzPhotoEditSlider(
            left,
            "shear Y (skew)",
            -60,
            60,
            shearY,
            { "${it}%" }
        ) { v ->
            shearY = v
            val cur = getSelectedLayer() as? ShapeLayer ?: return@addTzPhotoEditSlider
            val next = VectorCraftPathEngine.shearSubpaths(baseSubpaths, shearX / 100f, shearY / 100f)
            val fillEo = cur.customVectorPath?.fillEvenOdd ?: false
            val cvp = VectorPathNodeEditor.subpathsToSerializedPath(next, fillEo)
            updateSelectedLayerLive(cur.copy(shapeLabel = BoundedShapeLabel.CUSTOM_PATH, customVectorPath = cvp))
        }
    }
    return true
}
