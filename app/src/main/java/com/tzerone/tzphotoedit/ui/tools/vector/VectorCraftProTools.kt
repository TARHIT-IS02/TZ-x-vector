package com.tzerone.tzphotoedit.ui.tools

import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import com.tzerone.tzphotoedit.R
import com.tzerone.tzphotoedit.engine.VectorCraftAdvancedEngine
import com.tzerone.tzphotoedit.engine.VectorCraftColorAndSelectionEngine
import com.tzerone.tzphotoedit.engine.VectorCraftColorAndSelectionEngine.HarmonyRule
import com.tzerone.tzphotoedit.engine.VectorCraftDistortAndMeshEngine
import com.tzerone.tzphotoedit.engine.VectorCraftDistortAndMeshEngine.PerspectiveTilt
import com.tzerone.tzphotoedit.engine.VectorCraftDistortAndMeshEngine.WidthProfile
import com.tzerone.tzphotoedit.engine.VectorCraftMathAndMeasureEngine
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor
import com.tzerone.tzphotoedit.model.BoundedShapeLabel
import com.tzerone.tzphotoedit.model.CanvasLayer
import com.tzerone.tzphotoedit.model.FillType
import com.tzerone.tzphotoedit.model.ShapeLayer
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * VectorCraft Pro Tools panel for Android touch editing:
 * - Measure & Inspect (Arc Length, Area, Anchor Count, Subpaths, Size)
 * - Contour Rings (concentric offset rings)
 * - Path Precision (Extend Path, Slide Anchor, Chaikin Smooth, Douglas-Peucker Simplify)
 * - 3D & Parametric Shapes (Isometric Box, Gear, Squircle, 3-Point Arc, Dimension Callout)
 * - Perspective Tilt Warp (Left, Right, Top, Bottom + live slider)
 * - Variable-Width Stroke Outline (Taper, Eye, Wave, Flare)
 * - Objects Along Circle / Symbolism Scatter (editable Undo/Redo layer copies)
 * - Color Harmony Palette Generator (Complementary, Analogous, Triadic, Split-Comp, Monochrome)
 */
internal fun ToolPanelHost.buildVectorCraftProToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val shape = sel as? ShapeLayer ?: run {
        Toast.makeText(context, "Select a shape layer first", Toast.LENGTH_SHORT).show()
        return true
    }

    var baseSubpaths = try {
        VectorPathNodeEditor.extractSubpaths(shape)
    } catch (_: Throwable) {
        emptyList()
    }
    var activeTilt: PerspectiveTilt = PerspectiveTilt.LEFT
    var tiltStrength = 0
    var scatterSeed = 42

    fun applySubpaths(
        nextSps: List<VectorPathNodeEditor.EditableSubpath>,
        updateBase: Boolean = true,
        msg: String? = null
    ) {
        val cur = getSelectedLayer() as? ShapeLayer ?: return
        if (nextSps.isEmpty()) return
        try {
            val fillEo = cur.customVectorPath?.fillEvenOdd ?: false
            val updated = VectorPathNodeEditor.applySubpathsAndRecomputeBounds(cur, nextSps, fillEvenOdd = fillEo)
            updateSelectedLayerLive(updated)
            if (updateBase) baseSubpaths = nextSps
            if (!msg.isNullOrBlank()) {
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        } catch (t: Throwable) {
            Toast.makeText(context, t.message ?: "Vector Pro operation failed", Toast.LENGTH_SHORT).show()
        }
    }

    fun applyPerspective() {
        val cur = getSelectedLayer() as? ShapeLayer ?: return
        if (baseSubpaths.isEmpty()) return
        val s = tiltStrength / 100f
        val warped = VectorCraftDistortAndMeshEngine.applyPerspectiveTilt(baseSubpaths, activeTilt, s)
        val fillEo = cur.customVectorPath?.fillEvenOdd ?: false
        val cvp = VectorPathNodeEditor.subpathsToSerializedPath(warped, fillEo)
        updateSelectedLayerLive(cur.copy(shapeLabel = BoundedShapeLabel.CUSTOM_PATH, customVectorPath = cvp))
    }

    fun spawnHarmonySwatches(rule: HarmonyRule) {
        val cur = getSelectedLayer() as? ShapeLayer ?: return
        val proj = getProject()
        pushHistory(proj)
        val colors = VectorCraftColorAndSelectionEngine.generateHarmonyPalette(cur.color, rule)
        val swatchSize = max(44f, min(cur.width, cur.height) * 0.35f)
        val gap = swatchSize * 0.25f
        val startX = cur.x
        val startY = cur.y + cur.height + gap
        val copies = colors.mapIndexed { idx, argb ->
            cur.copy(
                id = UUID.randomUUID().toString(),
                name = "${cur.name} ${rule.label} ${idx + 1}",
                x = startX + idx * (swatchSize + gap),
                y = startY,
                width = swatchSize,
                height = swatchSize,
                fillType = FillType.COLOR,
                colorEnabled = true,
                color = argb
            )
        }
        updateProjectLive(proj.copy(layers = proj.layers + copies))
        val ratio = if (colors.size >= 2) {
            String.format(Locale.US, "%.2f:1", VectorCraftColorAndSelectionEngine.wcagContrastRatio(colors[0], colors[1]))
        } else "1.00:1"
        Toast.makeText(context, "Added ${copies.size} ${rule.label} swatches (contrast $ratio)", Toast.LENGTH_LONG).show()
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
            tiltStrength = 0
            refreshActiveTool()
        }
    ) { left ->
        val actionHs = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        bindScrollMemory("pills_vector_pro", actionHs)
        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(4))
        }

        lateinit var rebuildCards: () -> Unit
        rebuildCards = {
            actionRow.removeAllViews()

            // Inspect & Measure
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_edit, "Inspect", false, 74, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val info = VectorCraftMathAndMeasureEngine.inspectSubpaths(VectorPathNodeEditor.extractSubpaths(cur))
                    val msg = String.format(
                        Locale.US,
                        "Parts: %d | Nodes: %d | Len: %.0fpx | Area: %.0fpx² | %.0f×%.0f",
                        info.subpathCount, info.anchorCount, info.totalLengthPx, info.enclosedAreaPx2, info.widthPx, info.heightPx
                    )
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            )

            // Contour Rings
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_offset_path, "Contour x3", false, 80, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val rings = VectorCraftMathAndMeasureEngine.generateContourRings(
                        VectorPathNodeEditor.extractSubpaths(cur), ringCount = 3, stepDistancePx = 10f
                    )
                    applySubpaths(rings, true, "Generated 3 contour rings")
                }
            )

            // Smooth (Chaikin) & Simplify (Douglas-Peucker)
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_bezier, "Smooth", false, 74, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val next = VectorPathNodeEditor.extractSubpaths(cur).map {
                        VectorCraftDistortAndMeshEngine.smoothSubpathChaikin(it, iterations = 1)
                    }
                    applySubpaths(next, true, "Smoothed with Chaikin curve")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_bezier, "Simplify DP", false, 80, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val next = VectorPathNodeEditor.extractSubpaths(cur).map { sp ->
                        val simp = VectorCraftDistortAndMeshEngine.simplifyDouglasPeucker(sp.nodes, epsilonPx = 3.5f)
                        if (simp.size >= 2) sp.copy(nodes = simp) else sp
                    }
                    applySubpaths(next, true, "Simplified redundant anchors")
                }
            )

            // Extend Path & Slide Anchor
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_offset_path, "Extend +20", false, 80, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val sps = VectorPathNodeEditor.extractSubpaths(cur)
                    val next = VectorCraftMathAndMeasureEngine.extendOpenPath(sps, 0, 20f, 20f)
                    if (next == sps) {
                        Toast.makeText(context, "Select an open path to extend", Toast.LENGTH_SHORT).show()
                    } else {
                        applySubpaths(next, true, "Extended open path +20px")
                    }
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_edit, "Slide Node", false, 80, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val next = VectorCraftMathAndMeasureEngine.slideAnchorAlongPath(
                        VectorPathNodeEditor.extractSubpaths(cur), 0, 0, 0.25f
                    )
                    applySubpaths(next, true, "Slid anchor along edge")
                }
            )

            // Variable-width stroke outlines
            for (profile in WidthProfile.values()) {
                actionRow.addView(
                    createProBoxyCard(R.drawable.ic_effects, "W:${profile.label}", false, 78, 64) {
                        val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                        val w = max(12f, cur.stroke.width.coerceAtLeast(16f))
                        val expanded = VectorPathNodeEditor.extractSubpaths(cur).map { sp ->
                            VectorCraftDistortAndMeshEngine.expandVariableWidthStroke(sp, w, profile)
                        }
                        applySubpaths(expanded, true, "Expanded ${profile.label} stroke")
                    }
                )
            }

            // Perspective Tilt buttons
            for (tilt in PerspectiveTilt.values()) {
                actionRow.addView(
                    createProBoxyCard(
                        iconRes = R.drawable.ic_warp,
                        label = tilt.label,
                        active = activeTilt == tilt && tiltStrength != 0,
                        widthDp = 76,
                        heightDp = 64
                    ) {
                        activeTilt = tilt
                        if (tiltStrength == 0) tiltStrength = 40
                        applyPerspective()
                        rebuildCards()
                    }
                )
            }

            // 3D & Parametric Shapes
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_grid, "Iso Box 3D", false, 80, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(36f, min(cur.width, cur.height) * 0.42f)
                    applySubpaths(VectorCraftMathAndMeasureEngine.createIsometricBoxSubpaths(r, r * 1.1f, r), true, "Generated Isometric 3D Box")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_rotate, "Gear 10", false, 76, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(36f, min(cur.width, cur.height) * 0.46f)
                    applySubpaths(listOf(VectorCraftDistortAndMeshEngine.createGearSubpath(r, r, r, teeth = 10)), true, "Generated Gear")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_shape_builder, "Squircle", false, 76, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val rx = max(32f, cur.width * 0.46f)
                    val ry = max(32f, cur.height * 0.46f)
                    applySubpaths(listOf(VectorCraftDistortAndMeshEngine.createSuperellipseSubpath(rx, ry, rx, ry, power = 4f)), true, "Generated Squircle")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_shaper_half_arc, "3-Pt Arc", false, 76, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val w = max(64f, cur.width)
                    val h = max(64f, cur.height)
                    applySubpaths(listOf(VectorCraftMathAndMeasureEngine.createThreePointArc(0f, h * 0.8f, w * 0.5f, h * 0.1f, w, h * 0.8f)), true, "Generated 3-Point Arc")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_edit, "Dimension", false, 80, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val w = max(80f, cur.width)
                    val h = max(40f, cur.height * 0.5f)
                    applySubpaths(VectorCraftMathAndMeasureEngine.createDimensionSubpaths(10f, h, w - 10f, h, 20f), true, "Generated Dimension Callout")
                }
            )

            // Objects Along Path & Symbolism Scatter
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_rotate_copy, "Along Path", false, 80, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val sps = VectorPathNodeEditor.extractSubpaths(cur)
                    if (sps.isEmpty()) return@createProBoxyCard
                    val placements = VectorCraftMathAndMeasureEngine.distributeAlongPath(sps[0], count = 8)
                    if (placements.isEmpty()) return@createProBoxyCard
                    val proj = getProject()
                    pushHistory(proj)
                    val sz = max(22f, min(cur.width, cur.height) * 0.18f)
                    val copies = placements.mapIndexed { idx, pl ->
                        cur.copy(
                            id = UUID.randomUUID().toString(),
                            name = "${cur.name} Path ${idx + 1}",
                            x = cur.x + pl.x - sz * 0.5f,
                            y = cur.y + pl.y - sz * 0.5f,
                            width = sz,
                            height = sz,
                            rotation = pl.tangentAngleDeg
                        )
                    }
                    updateProjectLive(proj.copy(layers = proj.layers + copies))
                    Toast.makeText(context, "Placed ${copies.size} objects along path", Toast.LENGTH_SHORT).show()
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_effects, "Scatter x6", false, 80, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val proj = getProject()
                    pushHistory(proj)
                    scatterSeed += 7
                    val spread = max(60f, max(cur.width, cur.height) * 0.9f)
                    val transforms = VectorCraftColorAndSelectionEngine.generateSymbolScatter(6, spread, seed = scatterSeed)
                    val copies = transforms.mapIndexed { idx, tf ->
                        cur.copy(
                            id = UUID.randomUUID().toString(),
                            name = "${cur.name} Scatter ${idx + 1}",
                            x = cur.x + tf.dx,
                            y = cur.y + tf.dy,
                            width = cur.width * tf.scale,
                            height = cur.height * tf.scale,
                            rotation = cur.rotation + tf.rotationDeg
                        )
                    }
                    updateProjectLive(proj.copy(layers = proj.layers + copies))
                    Toast.makeText(context, "Scattered ${copies.size} symbol copies", Toast.LENGTH_SHORT).show()
                }
            )

            // Color Harmony Swatch Generators
            for (rule in HarmonyRule.values()) {
                actionRow.addView(
                    createProBoxyCard(R.drawable.ic_effects, "H:${rule.label}", false, 78, 64) {
                        spawnHarmonySwatches(rule)
                    }
                )
            }
        }
        rebuildCards()
        actionHs.addView(actionRow)
        left.addView(actionHs)

        addTzPhotoEditSlider(
            parent = left,
            label = "Perspective Tilt (${activeTilt.label})",
            min = -80,
            max = 80,
            current = tiltStrength,
            formatValue = { "${it}%" }
        ) { v ->
            tiltStrength = v
            applyPerspective()
        }
    }
    return true
}
