package com.haut.assistant.files

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream

/**
 * **文本 → PDF**（2026-11-30）。
 *
 * 用 Android 自带的 `PdfDocument`（API 19 起就有），不引任何第三方库。
 * A4 纸、自动换行、写满一页自动翻页。
 *
 * ## 为什么只做纯文本
 * 要保留 Word 的样式就得实现一个排版引擎，那是 WPS 的活。
 * 这里的目标是「把一段文字变成能发出去、能打印的 PDF」，并且**在界面上说清这一点**。
 */
object TextPdf {

    /** A4 @ 72dpi（PdfDocument 的单位是「点」）。 */
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 48f
    private const val LINE_GAP = 4f

    /**
     * 把段落画成 PDF。
     *
     * @param title 第一行用大字号写（可以是空串）
     */
    fun build(title: String, paragraphs: List<String>, textSizeSp: Float = 12f): ByteArray {
        val doc = PdfDocument()
        val paint = Paint().apply {
            isAntiAlias = true
            textSize = textSizeSp * 1.33f   // sp → pt 粗换算，够用
        }
        val titlePaint = Paint().apply {
            isAntiAlias = true
            textSize = (textSizeSp + 5f) * 1.33f
            isFakeBoldText = true
        }
        val usable = PAGE_W - MARGIN * 2
        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
        var canvas = page.canvas
        var y = MARGIN + titlePaint.textSize

        if (title.isNotBlank()) {
            for (line in wrap(title, titlePaint, usable)) {
                canvas.drawText(line, MARGIN, y, titlePaint)
                y += titlePaint.textSize + LINE_GAP
            }
            y += LINE_GAP * 2
        }

        fun newPage() {
            doc.finishPage(page)
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
            canvas = page.canvas
            y = MARGIN + paint.textSize
        }

        for (p in paragraphs) {
            for (line in wrap(p, paint, usable)) {
                if (y > PAGE_H - MARGIN) newPage()
                canvas.drawText(line, MARGIN, y, paint)
                y += paint.textSize + LINE_GAP
            }
            y += LINE_GAP * 2   // 段间距
        }
        doc.finishPage(page)

        val out = ByteArrayOutputStream()
        doc.writeTo(out)
        doc.close()
        return out.toByteArray()
    }

    /**
     * 按像素宽度折行。
     *
     * 中文没有空格可依赖，所以**逐字测量**；英文单词被拆开也无所谓（这一版不追求排版）。
     */
    fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (text.isEmpty()) return listOf("")
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (ch in text) {
            val next = sb.toString() + ch
            if (paint.measureText(next) > maxWidth) {
                if (sb.isEmpty()) {
                    // 单个字符就超宽（超大字号）：硬放一个，避免死循环
                    out.add(next)
                    sb.setLength(0)
                } else {
                    out.add(sb.toString())
                    sb.setLength(0)
                    sb.append(ch)
                }
            } else {
                sb.setLength(0)
                sb.append(next)
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }
}
