package com.tzerone.tzphotoedit.ui.tools

import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import com.tzerone.tzphotoedit.R
import com.tzerone.tzphotoedit.engine.VectorCraftAdvancedEngine
import com.tzerone.tzphotoedit.engine.VectorCraftAdvancedEngine.EnvelopeStyle
import com.tzerone.tzphotoedit.engine.VectorCraftPathEngine
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor
import com.tzerone.tzphotoedit.model.BoundedShapeLabel
import com.tzerone.tzphotoedit.model.CanvasLayer
import com.tzerone.tzphotoedit.model.ShapeLayer
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * VectorCraft Studio tool panel for Android touch editing:
 * - Envelope Distort (Arc, Flag, Wave, Bulge, Fish, Rise + live Bend % slider)
 * - Repeat generators (Radial 6/8/12, Grid 2x2/3x3, Mirror H) creating editable ShapeLayer copies with Undo/Redo
 * - Path & Compound helpers (Offset +10 / -10, Path Eraser Center, Release Parts)
 * - Vector Graphs & Parametric Primitives (Bar Chart, Pie Chart, Polygon 6/8, Star 5/8, Arc, Spiral)
 */
internal fun ToolPanelHost.buildVectorCraftStudioToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val shape = sel as? ShapeLayer ?: run {
        Toast.makeText(context, "Select a shape layer first", Toast.LENGTH_SHORT).show()
        return true
    }

    var baseSubpaths = try {
        VectorPathNodeEditor.extractSubpaths(shape)
    } catch (_: Throwable) {
        emptyList()
    }
    var activeEnvelope: EnvelopeStyle = EnvelopeStyle.ARC
    var bendPct = 0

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
            if (updateBase) {
                baseSubpaths = nextSps
            }
            if (!msg.isNullOrBlank()) {
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        } catch (t: Throwable) {
            Toast.makeText(context, t.message ?: "Vector studio operation failed", Toast.LENGTH_SHORT).show()
        }
    }

    fun applyCurrentEnvelope() {
        val cur = getSelectedLayer() as? ShapeLayer ?: return
        if (baseSubpaths.isEmpty()) return
        val amount = bendPct / 100f
        val warped = VectorCraftAdvancedEngine.applyEnvelopeWarp(
            subpaths = baseSubpaths,
            style = activeEnvelope,
            bend = amount
        )
        val fillEo = cur.customVectorPath?.fillEvenOdd ?: false
        val cvp = VectorPathNodeEditor.subpathsToSerializedPath(warped, fillEo)
        updateSelectedLayerLive(cur.copy(shapeLabel = BoundedShapeLabel.CUSTOM_PATH, customVectorPath = cvp))
    }

    fun spawnRepeatCopies(
        label: String,
        transforms: List<VectorCraftAdvancedEngine.RepeatTransform>,
        skipFirst: Boolean = true
    ) {
        val cur = getSelectedLayer() as? ShapeLayer ?: return
        val proj = getProject()
        pushHistory(proj)
        val startIdx = if (skipFirst) 1 else 0
        val newLayers = ArrayList<ShapeLayer>()
        for (i in startIdx until transforms.size) {
            val tf = transforms[i]
            val nextSps = if (tf.flipH) {
                try {
                    VectorCraftPathEngine.reflectSubpaths(VectorPathNodeEditor.extractSubpaths(cur), horizontal = true)
                } catch (_: Throwable) {
                    emptyList()
                }
            } else {
                emptyList()
            }
            val cvp = if (nextSps.isNotEmpty()) {
                VectorPathNodeEditor.subpathsToSerializedPath(nextSps, cur.customVectorPath?.fillEvenOdd ?: false)
            } else {
                cur.customVectorPath
            }
            val copy = cur.copy(
                id = UUID.randomUUID().toString(),
                name = "${cur.name} $label $i",
                x = cur.x + tf.offsetX,
                y = cur.y + tf.offsetY,
                rotation = cur.rotation + tf.rotationDeg,
                shapeLabel = if (tf.flipH && nextSps.isNotEmpty()) BoundedShapeLabel.CUSTOM_PATH else cur.shapeLabel,
                customVectorPath = cvp
            )
            newLayers.add(copy)
        }
        val nextProject = proj.copy(layers = proj.layers + newLayers)
        updateProjectLive(nextProject)
        Toast.makeText(context, "Added ${newLayers.size} $label copies", Toast.LENGTH_SHORT).show()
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
            bendPct = 0
            refreshActiveTool()
        }
    ) { left ->
        // Row 1: Envelope Distort + Repeat + Path Ops + Graphs/Primitives
        val actionHs = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        bindScrollMemory("pills_vector_studio", actionHs)
        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(4))
        }

        lateinit var rebuildCards: () -> Unit
        rebuildCards = {
            actionRow.removeAllViews()

            // Envelope distort styles
            for (style in EnvelopeStyle.values()) {
                actionRow.addView(
                    createProBoxyCard(
                        iconRes = R.drawable.ic_warp,
                        label = style.label,
                        active = activeEnvelope == style && bendPct != 0,
                        widthDp = 76,
                        heightDp = 64
                    ) {
                        activeEnvelope = style
                        if (bendPct == 0) bendPct = 35
                        applyCurrentEnvelope()
                        rebuildCards()
                    }
                )
            }

            // Repeat generators
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_rotate_copy, "Radial 6", false, 76, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(48f, max(cur.width, cur.height) * 0.85f)
                    spawnRepeatCopies("Radial", VectorCraftAdvancedEngine.buildRadialRepeatCopies(6, r))
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_rotate_copy, "Radial 8", false, 76, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(56f, max(cur.width, cur.height) * 0.95f)
                    spawnRepeatCopies("Radial", VectorCraftAdvancedEngine.buildRadialRepeatCopies(8, r))
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_rotate_copy, "Radial 12", false, 78, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(68f, max(cur.width, cur.height) * 1.15f)
                    spawnRepeatCopies("Radial", VectorCraftAdvancedEngine.buildRadialRepeatCopies(12, r))
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_grid, "Grid 2x2", false, 76, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    spawnRepeatCopies("Grid", VectorCraftAdvancedEngine.buildGridRepeatCopies(2, 2, cur.width * 1.1f, cur.height * 1.1f), skipFirst = false)
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_grid, "Grid 3x3", false, 76, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    spawnRepeatCopies("Grid", VectorCraftAdvancedEngine.buildGridRepeatCopies(3, 3, cur.width * 1.1f, cur.height * 1.1f), skipFirst = false)
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_shape_mirror, "Mirror H", false, 76, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val tf = VectorCraftAdvancedEngine.buildMirrorRepeatCopy(axisOffsetPx = cur.width * 0.55f, horizontal = true)
                    spawnRepeatCopies("Mirror", listOf(tf), skipFirst = false)
                }
            )

            // Offset Path & Path Eraser & Compound Release
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_offset_path, "Offset +10", false, 78, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val next = VectorCraftAdvancedEngine.offsetSubpaths(VectorPathNodeEditor.extractSubpaths(cur), 10f)
                    applySubpaths(next, updateBase = true, msg = "Offset +10px")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_offset_path, "Offset -10", false, 78, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val next = VectorCraftAdvancedEngine.offsetSubpaths(VectorPathNodeEditor.extractSubpaths(cur), -10f)
                    applySubpaths(next, updateBase = true, msg = "Offset -10px")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_delete, "Erase Ctr", false, 78, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val sps = VectorPathNodeEditor.extractSubpaths(cur)
                    val bb = VectorCraftAdvancedEngine.computeBounds(sps) ?: return@createProBoxyCard
                    val rad = max(12f, min(bb.width, bb.height) * 0.22f)
                    val next = VectorCraftAdvancedEngine.eraseNodesInRadius(sps, bb.centerX, bb.centerY, rad)
                    if (next.isEmpty()) {
                        Toast.makeText(context, "Too few points left after erase", Toast.LENGTH_SHORT).show()
                    } else {
                        applySubpaths(next, updateBase = true, msg = "Erased center nodes")
                    }
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_shape_builder, "Split Parts", false, 78, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val sps = VectorPathNodeEditor.extractSubpaths(cur)
                    if (sps.size < 2) {
                        Toast.makeText(context, "Shape has only 1 subpath", Toast.LENGTH_SHORT).show()
                        return@createProBoxyCard
                    }
                    val proj = getProject()
                    pushHistory(proj)
                    val fillEo = cur.customVectorPath?.fillEvenOdd ?: false
                    val parts = sps.mapIndexed { idx, sp ->
                        val partShape = VectorPathNodeEditor.applySubpathsAndRecomputeBounds(
                            cur.copy(id = UUID.randomUUID().toString(), name = "${cur.name} Part ${idx + 1}"),
                            listOf(sp),
                            fillEvenOdd = fillEo
                        )
                        partShape
                    }
                    val remaining = proj.layers.filterNot { it.id == cur.id }
                    updateProjectLive(proj.copy(layers = remaining + parts))
                    onSelectLayerIds(setOf(parts.first().id))
                    Toast.makeText(context, "Split into ${parts.size} editable layers", Toast.LENGTH_SHORT).show()
                }
            )

            // Vector Graphs & Parametric Primitives
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_grid, "Bar Chart", false, 78, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val w = max(64f, cur.width)
                    val h = max(64f, cur.height)
                    val sps = VectorCraftAdvancedEngine.createBarChartSubpaths(0f, 0f, w, h)
                    applySubpaths(sps, updateBase = true, msg = "Generated Bar Chart")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_shaper_half_arc, "Pie Chart", false, 78, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(32f, min(cur.width, cur.height) * 0.45f)
                    val sps = VectorCraftAdvancedEngine.createPieChartSubpaths(r, r, r)
                    applySubpaths(sps, updateBase = true, msg = "Generated Pie Chart")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_shaper_pentagon, "Polygon 6", false, 78, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(32f, min(cur.width, cur.height) * 0.45f)
                    applySubpaths(listOf(VectorCraftPathEngine.createPolygonSubpath(r, r, r, sides = 6)), true, "Hexagon ready")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_shaper_octagon, "Polygon 8", false, 78, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(32f, min(cur.width, cur.height) * 0.45f)
                    applySubpaths(listOf(VectorCraftPathEngine.createPolygonSubpath(r, r, r, sides = 8)), true, "Octagon ready")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_effects, "Star 8", false, 74, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(32f, min(cur.width, cur.height) * 0.45f)
                    applySubpaths(listOf(VectorCraftPathEngine.createStarSubpath(r, r, r, r * 0.48f, points = 8)), true, "8-point star ready")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_shaper_half_arc, "Arc", false, 72, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val rx = max(32f, cur.width * 0.45f)
                    val ry = max(32f, cur.height * 0.45f)
                    applySubpaths(listOf(VectorCraftPathEngine.createArcSubpath(rx, ry, rx, ry, -180f, 180f)), true, "Arc ready")
                }
            )
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_rotate, "Spiral", false, 72, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val r = max(32f, min(cur.width, cur.height) * 0.45f)
                    applySubpaths(listOf(VectorCraftPathEngine.createSpiralSubpath(r, r, r, turns = 3f)), true, "Spiral ready")
                }
            )
        }
        rebuildCards()
        actionHs.addView(actionRow)
        left.addView(actionHs)

        // Envelope bend slider (-100% .. +100%)
        addTzPhotoEditSlider(
            parent = left,
            label = "Envelope Bend (${activeEnvelope.label})",
            min = -100,
            max = 100,
            current = bendPct,
            formatValue = { "${it}%" }
        ) { v ->
            bendPct = v
            applyCurrentEnvelope()
        }
    }
    return true
}
