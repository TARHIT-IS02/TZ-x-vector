package com.tzerone.tzphotoedit.ui.tools

import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import com.tzerone.tzphotoedit.R
import com.tzerone.tzphotoedit.engine.VectorCraftPrecisionToolsEngine
import com.tzerone.tzphotoedit.engine.VectorCraftPrecisionToolsEngine.RecolorMode
import com.tzerone.tzphotoedit.engine.VectorPathNodeEditor
import com.tzerone.tzphotoedit.model.CanvasLayer
import com.tzerone.tzphotoedit.model.FillType
import com.tzerone.tzphotoedit.model.ShapeLayer
import kotlin.math.max
import kotlin.math.min

/**
 * VectorCraft Precision Lab panel for Android touch editing:
 * - Calligraphic Brush nib expansion (45°, 0°, 90°, Ribbon + live diameter slider)
 * - Extended Vector Charts (Line Chart, Area Chart, Radar Chart, Donut Chart)
 * - Precision Layout & Snapping (9-Slice Grid, Elbow Connector, Snap Grid 16/32, Weave Gap, Tangent Circle)
 * - OKLab Perceptual Recolor (Invert, Grayscale, Sepia, Vibrant)
 */
internal fun ToolPanelHost.buildVectorCraftLabToolUi(body: LinearLayout, sel: CanvasLayer?): Boolean {
    val shape = sel as? ShapeLayer ?: run {
        Toast.makeText(context, "Select a shape layer first", Toast.LENGTH_SHORT).show()
        return true
    }
    var nibDiameter = 22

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
            Toast.makeText(context, t.message ?: "Vector Lab operation failed", Toast.LENGTH_SHORT).show()
        }
    }

    buildPopupShell(
        body = body,
        centerVertically = false,
        onReset = {
            val orig = snapshotBeforeEdit?.layers?.firstOrNull { it.id == shape.id } as? ShapeLayer
            if (orig != null) updateSelectedLayerLive(orig)
            refreshActiveTool()
        }
    ) { left ->
        val actionHs = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        bindScrollMemory("pills_vector_lab", actionHs)
        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(4))
        }

        // Calligraphic Brush Nibs
        for ((lbl, ang) in listOf("Calli 45°" to 45f, "Calli 0°" to 0f, "Calli 90°" to 90f)) {
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_bezier, lbl, false, 78, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val expanded = VectorPathNodeEditor.extractSubpaths(cur).map {
                        VectorCraftPrecisionToolsEngine.expandCalligraphicStroke(it, nibDiameter.toFloat(), ang)
                    }
                    applySubpaths(expanded, "Applied $lbl nib (${nibDiameter}px)")
                }
            )
        }

        // Extended Vector Charts
        actionRow.addView(
            createProBoxyCard(R.drawable.ic_grid, "Line Chart", false, 80, 64) {
                val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                val sp = VectorCraftPrecisionToolsEngine.createLineChartSubpath(0f, 0f, max(64f, cur.width), max(48f, cur.height))
                applySubpaths(listOf(sp), "Generated Line Chart")
            }
        )
        actionRow.addView(
            createProBoxyCard(R.drawable.ic_grid, "Area Chart", false, 80, 64) {
                val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                val sp = VectorCraftPrecisionToolsEngine.createAreaChartSubpath(0f, 0f, max(64f, cur.width), max(48f, cur.height))
                applySubpaths(listOf(sp), "Generated Area Chart")
            }
        )
        actionRow.addView(
            createProBoxyCard(R.drawable.ic_shaper_pentagon, "Radar Chrt", false, 80, 64) {
                val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                val r = max(32f, min(cur.width, cur.height) * 0.45f)
                val sp = VectorCraftPrecisionToolsEngine.createRadarChartSubpath(r, r, r)
                applySubpaths(listOf(sp), "Generated Radar Chart")
            }
        )
        actionRow.addView(
            createProBoxyCard(R.drawable.ic_shaper_half_arc, "Donut Chrt", false, 80, 64) {
                val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                val r = max(32f, min(cur.width, cur.height) * 0.45f)
                val sps = VectorCraftPrecisionToolsEngine.createDonutChartSubpaths(r, r, r)
                applySubpaths(sps, "Generated Donut Chart")
            }
        )

        // Precision Layout & Snapping
        actionRow.addView(
            createProBoxyCard(R.drawable.ic_grid, "9-Slice", false, 74, 64) {
                val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                val sps = VectorCraftPrecisionToolsEngine.createNineSliceGridSubpaths(0f, 0f, max(64f, cur.width), max(64f, cur.height))
                applySubpaths(sps, "Created 9-Slice grid")
            }
        )
        actionRow.addView(
            createProBoxyCard(R.drawable.ic_offset_path, "Elbow Link", false, 80, 64) {
                val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                val sp = VectorCraftPrecisionToolsEngine.createOrthogonalConnector(0f, 0f, max(64f, cur.width), max(64f, cur.height))
                applySubpaths(listOf(sp), "Created elbow connector")
            }
        )
        actionRow.addView(
            createProBoxyCard(R.drawable.ic_edit, "Tangent O", false, 78, 64) {
                val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                val sp = VectorCraftPrecisionToolsEngine.createTangentCircleSubpath(0f, 0f, max(64f, cur.width), max(64f, cur.height))
                applySubpaths(listOf(sp), "Created tangent circle")
            }
        )
        actionRow.addView(
            createProBoxyCard(R.drawable.ic_grid, "Snap 16px", false, 78, 64) {
                val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                val snapped = VectorCraftPrecisionToolsEngine.snapSubpathsToGrid(VectorPathNodeEditor.extractSubpaths(cur), 16f)
                applySubpaths(snapped, "Snapped nodes to 16px grid")
            }
        )
        actionRow.addView(
            createProBoxyCard(R.drawable.ic_grid, "Snap 32px", false, 78, 64) {
                val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                val snapped = VectorCraftPrecisionToolsEngine.snapSubpathsToGrid(VectorPathNodeEditor.extractSubpaths(cur), 32f)
                applySubpaths(snapped, "Snapped nodes to 32px grid")
            }
        )
        actionRow.addView(
            createProBoxyCard(R.drawable.ic_shape_builder, "Weave Gap", false, 78, 64) {
                val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                val sps = VectorPathNodeEditor.extractSubpaths(cur).flatMap {
                    VectorCraftPrecisionToolsEngine.splitForWeaveGap(it)
                }
                applySubpaths(sps, "Split path for weave gap")
            }
        )

        // OKLab Perceptual Recolor
        for (mode in RecolorMode.values()) {
            actionRow.addView(
                createProBoxyCard(R.drawable.ic_effects, mode.label, false, 74, 64) {
                    val cur = getSelectedLayer() as? ShapeLayer ?: return@createProBoxyCard
                    val nextColor = VectorCraftPrecisionToolsEngine.applyRecolor(cur.color, mode)
                    updateSelectedLayerLive(cur.copy(fillType = FillType.COLOR, colorEnabled = true, color = nextColor))
                    Toast.makeText(context, "Recolored: ${mode.label}", Toast.LENGTH_SHORT).show()
                }
            )
        }

        actionHs.addView(actionRow)
        left.addView(actionHs)

        addTzPhotoEditSlider(
            parent = left,
            label = "Calligraphic Nib Diameter",
            min = 4,
            max = 80,
            current = nibDiameter,
            formatValue = { "${it}px" }
        ) { v ->
            nibDiameter = v
        }
    }
    return true
}
