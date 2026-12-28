package com.tzerone.tzphotoedit.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import com.tzerone.tzphotoedit.model.ProjectState
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Pure Android SDK PDF exporter for the active artboard of TZ Photo Edit.
 * Uses [android.graphics.pdf.PdfDocument] with zero third-party dependencies.
 */
object PdfArtboardExporter {

    data class PdfExportResult(
        val success: Boolean,
        val file: File? = null,
        val errorMessage: String? = null
    )

    /**
     * Renders the provided [bitmap] into a single-page PDF file at [outputFile].
     * Scales page dimensions safely to standard print bounds while preserving aspect ratio.
     */
    fun exportBitmapToPdf(
        bitmap: Bitmap,
        outputFile: File,
        pageWidthPt: Int = bitmap.width.coerceIn(72, 4096)
    ): PdfExportResult {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return PdfExportResult(false, errorMessage = "Invalid bitmap for PDF export")
        }
        val doc = PdfDocument()
        return try {
            val safeW = pageWidthPt.coerceIn(72, 4096)
            val safeH = ((safeW.toFloat() * bitmap.height.toFloat()) / bitmap.width.toFloat())
                .roundToInt()
                .coerceIn(72, 4096)
            val pageInfo = PdfDocument.PageInfo.Builder(safeW, safeH, 1).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(bitmap, null, Rect(0, 0, safeW, safeH), paint)
            doc.finishPage(page)

            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { fos ->
                doc.writeTo(fos)
                fos.flush()
            }
            PdfExportResult(true, file = outputFile)
        } catch (t: Throwable) {
            PdfExportResult(false, errorMessage = t.message ?: "PDF export failed")
        } finally {
            try {
                doc.close()
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Renders the active artboard of [project] directly into a PDF file via [TzPhotoEditRenderer].
     */
    fun exportActiveArtboardToPdf(
        context: Context,
        project: ProjectState,
        outputFile: File,
        maxDimensionPx: Int = 2048
    ): PdfExportResult {
        val ab = project.activeArtboard()
        if (ab.width <= 0 || ab.height <= 0) {
            return PdfExportResult(false, errorMessage = "Artboard has invalid size")
        }
        val maxSide = maxOf(ab.width, ab.height)
        val scale = if (maxSide > maxDimensionPx) maxDimensionPx.toFloat() / maxSide.toFloat() else 1f
        val bmpW = (ab.width.toFloat() * scale).roundToInt().coerceIn(64, 4096)
        val bmpH = (ab.height.toFloat() * scale).roundToInt().coerceIn(64, 4096)
        var rendered: Bitmap? = null
        return try {
            rendered = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(rendered)
            canvas.save()
            canvas.scale(scale, scale)
            canvas.translate(-ab.x, -ab.y)
            TzPhotoEditRenderer.renderProject(
                context = context,
                canvas = canvas,
                project = project,
                skipTransparentBg = false,
                clipToArtboard = true,
                useLayerCache = false
            )
            canvas.restore()
            exportBitmapToPdf(rendered, outputFile, bmpW)
        } catch (t: Throwable) {
            PdfExportResult(false, errorMessage = t.message ?: "PDF render failed")
        } finally {
            try {
                rendered?.recycle()
            } catch (_: Throwable) {
            }
        }
    }
}
