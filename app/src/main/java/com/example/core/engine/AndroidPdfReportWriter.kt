package com.example.core.engine

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream

/**
 * Real Android multi-page PDF exporter using [android.graphics.pdf.PdfDocument] (#20).
 */
object AndroidPdfReportWriter {

    fun writePdf(destFile: File, title: String, markdownContent: String): File {
        destFile.parentFile?.mkdirs()
        val lines = ReportExporter.buildPlainTextLines(markdownContent)
        val doc = PdfDocument()
        val pageW = 595 // A4 @ 72dpi
        val pageH = 842
        val marginX = 40f
        val startY = 56f
        val maxY = pageH - 46f
        val lineHeight = 14f

        val titlePaint = Paint().apply {
            color = Color.rgb(185, 16, 21)
            textSize = 15f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.rgb(30, 34, 42)
            textSize = 9.5f
            isAntiAlias = true
        }
        val footerPaint = Paint().apply {
            color = Color.rgb(120, 126, 138)
            textSize = 8f
            isAntiAlias = true
        }

        val wrapped = wrapLines(lines, 92)
        var lineIdx = 0
        var pageNum = 1

        while (lineIdx < wrapped.size || pageNum == 1) {
            val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            var y = startY
            if (pageNum == 1) {
                canvas.drawText(title.take(58), marginX, y, titlePaint)
                y += 22f
            }
            while (lineIdx < wrapped.size && y <= maxY) {
                canvas.drawText(wrapped[lineIdx], marginX, y, bodyPaint)
                y += lineHeight
                lineIdx++
            }
            canvas.drawText("ByteLab v0.0.3 Report  •  Page $pageNum", marginX, pageH - 22f, footerPaint)
            doc.finishPage(page)
            pageNum++
            if (lineIdx >= wrapped.size) break
        }

        FileOutputStream(destFile).use { out ->
            doc.writeTo(out)
        }
        doc.close()
        return destFile
    }

    private fun wrapLines(lines: List<String>, maxChars: Int): List<String> {
        val out = ArrayList<String>(lines.size)
        for (raw in lines) {
            if (raw.length <= maxChars) {
                out.add(raw)
                continue
            }
            var remaining = raw
            while (remaining.length > maxChars) {
                val breakAt = remaining.lastIndexOf(' ', maxChars).takeIf { it > 16 } ?: maxChars
                out.add(remaining.substring(0, breakAt).trimEnd())
                remaining = remaining.substring(breakAt).trimStart()
            }
            if (remaining.isNotEmpty()) out.add(remaining)
        }
        return out
    }
}
