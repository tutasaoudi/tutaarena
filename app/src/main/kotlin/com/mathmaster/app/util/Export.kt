package com.mathmaster.app.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.core.content.FileProvider
import com.mathmaster.engine.SolveResult
import java.io.File
import java.io.FileOutputStream

/** PDF / PNG export and sharing helpers (all files stay inside the app cache). */
object Export {

    private fun exportDir(context: Context): File =
        File(context.cacheDir, "exports").apply { if (!exists()) mkdirs() }

    fun savePng(context: Context, bitmap: Bitmap, name: String): File {
        val file = File(exportDir(context), if (name.endsWith(".png")) name else "$name.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    fun share(context: Context, file: File, mime: String) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, null))
        } catch (e: Exception) {
            Toast.makeText(context, "Share failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun shareText(context: Context, text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    /** Builds a printable PDF with full Arabic/French shaping through StaticLayout. */
    fun resultPdf(
        context: Context,
        title: String,
        input: String,
        result: SolveResult
    ): File {
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 46f
        val contentWidth = (pageWidth - 2 * margin).toInt()

        val titlePaint = TextPaint().apply {
            isAntiAlias = true
            color = Color.rgb(30, 45, 120)
            textSize = 18f
            isFakeBoldText = true
        }
        val headingPaint = TextPaint().apply {
            isAntiAlias = true
            color = Color.rgb(15, 15, 25)
            textSize = 13f
            isFakeBoldText = true
        }
        val bodyPaint = TextPaint().apply {
            isAntiAlias = true
            color = Color.rgb(40, 40, 50)
            textSize = 12f
        }
        val monoPaint = TextPaint().apply {
            isAntiAlias = true
            color = Color.rgb(20, 60, 110)
            textSize = 12f
        }

        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas: AndroidCanvas = page.canvas
        var y = margin + 12f

        fun newPageIfNeeded(needed: Float) {
            if (y + needed > pageHeight - margin) {
                doc.finishPage(page)
                pageNumber++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                canvas = page.canvas
                y = margin + 12f
                val footer = Paint().apply { color = Color.GRAY; textSize = 9f }
                canvas.drawText("Math Master · Mohamed Saoudi · 00213657348908 · $pageNumber", margin, pageHeight - 20f, footer)
            }
        }

        fun paragraph(text: String, paint: TextPaint, spacing: Float = 6f) {
            if (text.isBlank()) return
            val layout = StaticLayout.Builder
                .obtain(text, 0, text.length, paint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1f)
                .build()
            newPageIfNeeded(layout.height + spacing)
            canvas.save()
            canvas.translate(margin, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + spacing
        }

        paragraph("MATH MASTER", titlePaint, 4f)
        paragraph(title, headingPaint, 2f)
        paragraph("Input: $input", bodyPaint)
        paragraph(result.summary, headingPaint)
        if (result.latex.isNotBlank()) {
            paragraph(LatexPretty.pretty(result.latex), monoPaint)
        }
        paragraph(if (result.exact) "Exact answer" else "Approximate answer", bodyPaint)
        y += 6f
        for ((index, step) in result.steps.withIndex()) {
            paragraph("${index + 1}. ${step.title}", headingPaint, 2f)
            if (step.latex.isNotBlank()) paragraph(LatexPretty.pretty(step.latex), monoPaint, 4f)
            if (step.note.isNotBlank()) paragraph(step.note, bodyPaint, 4f)
        }
        paragraph("Generated by Math Master — all computations performed on the device.", bodyPaint)
        paragraph("Developer: Mohamed Saoudi — 00213657348908", bodyPaint)

        doc.finishPage(page)
        val file = File(exportDir(context), "mathmaster-result.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }
}
