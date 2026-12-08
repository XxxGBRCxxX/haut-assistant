package com.haut.assistant.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.haut.assistant.data.model.Course
import com.haut.assistant.core.time.TimeEngine
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把导出内容真正写成文件（PDF / PNG），并给出分享用的 `content://` 地址。
 *
 * ## 需求里那条降级策略就落在这里
 *
 * 需求文档第 5、6 条要求「PDF 接口失效时改用页面渲染图片替代」。本工程的 PDF
 * **不是从教务下载的**，而是自己用 [PdfDocument] 画的 —— 所以失效点不是对面，
 * 而是本机（存储满、系统 PDF 服务异常）。因此：[writeDoc] 先试 PDF，
 * 失败就改用图片，并在 [Outcome.Ok.note] 里**如实说明换了容器**，
 * 调用方必须把这句话显示出来，不许静默替换。
 *
 * ## 一个 Outome 而不是抛异常
 *
 * 界面要的是「一句话告诉用户成没成」。抛异常会让每个调用点都写一遍 try/catch，
 * 漏一个就是崩溃。这里把三种结果收进 [Outcome]：写成了（[Outcome.Ok]）、
 * 没写成的**原因**（[Outcome.Fail]）。
 */
object ExportWriter {

    const val MIME_PDF = "application/pdf"
    const val MIME_PNG = "image/png"

    /** 写文件的结果。`note` 非空时调用方**必须显示**（它说明换了容器或做了降级）。 */
    sealed interface Outcome {
        data class Ok(val file: File, val what: String, val note: String = "") : Outcome
        data class Fail(val message: String) : Outcome
    }

    // ------------------------------------------------------------------ 目录

    /** 导出目录：`filesDir/exports`。与 FileProvider 的白名单（`res/xml/file_paths.xml`）必须一致。 */
    fun exportDir(ctx: Context): File {
        val dir = File(ctx.filesDir, "exports")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /** 时间戳：`20260214-1035`。文件名里不用冒号（FAT/exFAT 上非法）。 */
    fun stamp(now: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(now))

    /**
     * 同名文件自动加后缀。
     *
     * 同一分钟里连点两次「导出」是常事（第一次没看清），覆盖掉第一份会让用户
     * 以为「点了没反应」，而实际上第一份已经在分享面板里发出去了。
     */
    private fun unique(dir: File, name: String): File {
        val f = File(dir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        for (i in 2..200) {
            val c = File(dir, "$base-$i$ext")
            if (!c.exists()) return c
        }
        return File(dir, "$base-${System.currentTimeMillis()}$ext")
    }

    // ------------------------------------------------------------------ 文本类文档

    /**
     * 先试 PDF，再退图片。
     *
     * @param baseName 文件名主干；空则用文档标题
     */
    fun writeDoc(ctx: Context, doc: ExportData.Doc, baseName: String = ""): Outcome {
        val first = writePdf(ctx, doc, baseName)
        if (first is Outcome.Ok) return first
        val why = (first as? Outcome.Fail)?.message ?: "未知原因"
        val second = writeImage(ctx, doc, baseName)
        return when (second) {
            is Outcome.Ok -> second.copy(
                note = "PDF 没能生成（$why），已经改成导出图片。"
            )
            is Outcome.Fail -> Outcome.Fail("PDF 和图片都没能生成：$why；${second.message}")
        }
    }

    /** 写成 PDF（A4 竖版，一页 [ExportPages.LINES_FIRST_PAGE] 行起）。 */
    fun writePdf(ctx: Context, doc: ExportData.Doc, baseName: String = ""): Outcome {
        val pages = ExportPages.pages(doc)
        if (pages.isEmpty()) return Outcome.Fail("这份内容里没有可导出的字")
        val title = if (baseName.isNotBlank()) baseName else doc.title
        val file = unique(exportDir(ctx), ExportPages.fileName(title, stamp(), "pdf"))
        val pdf = PdfDocument()
        try {
            val cell = (PAGE_W - MARGIN * 2f) / ExportPages.WIDTH
            val paint = gridPaint(cell, Color.BLACK)
            val lineHeight = (PAGE_H - MARGIN * 2f) / ExportPages.LINES_FIRST_PAGE
            val aux = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                color = Color.BLACK
                textSize = lineHeight * 0.68f
            }
            val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.MONOSPACE
                color = 0xFF555555.toInt()
                textSize = lineHeight * 0.6f
            }
            pages.forEachIndexed { index, lines ->
                val info = PdfDocument.PageInfo.Builder(PAGE_W.toInt(), PAGE_H.toInt(), index + 1).create()
                val page = pdf.startPage(info)
                val canvas = page.canvas
                canvas.drawColor(Color.WHITE)
                var y = MARGIN + lineHeight * 0.78f
                val header = ExportPages.headerOf(doc, index)
                if (header.isNotEmpty()) {
                    canvas.drawText(header, MARGIN, y, aux)
                    y += lineHeight
                }
                for (line in lines) {
                    drawGridLine(canvas, line, MARGIN, y, cell, paint)
                    y += lineHeight
                }
                val foot = "第 ${index + 1} / ${pages.size} 页"
                val w = mono.measureText(foot)
                canvas.drawText(foot, PAGE_W - MARGIN - w, PAGE_H - MARGIN * 0.6f, mono)
                pdf.finishPage(page)
            }
            FileOutputStream(file).use { pdf.writeTo(it) }
        } catch (e: Exception) {
            runCatching { pdf.close() }
            runCatching { file.delete() }
            return Outcome.Fail(describe(e))
        }
        runCatching { pdf.close() }
        return Outcome.Ok(file, "PDF")
    }

    /**
     * 写成一张长图（PNG）。
     *
     * 长文档只出一张图：分成十几张让用户在分享面板里挑，等于把分页的活
     * 推给了用户。太高时**整体等比缩小**而不是截断 —— 截断会静默丢掉后面的课。
     */
    fun writeImage(ctx: Context, doc: ExportData.Doc, baseName: String = ""): Outcome {
        val lines = ExportPages.lines(doc)
        if (lines.isEmpty()) return Outcome.Fail("这份内容里没有可导出的字")
        val title = if (baseName.isNotBlank()) baseName else doc.title
        val file = unique(exportDir(ctx), ExportPages.fileName(title, stamp(), "png"))
        var cell = (IMAGE_W - MARGIN_IMG * 2f) / ExportPages.WIDTH
        var lineHeight = cell * 2.15f
        val header = ExportPages.headerOf(doc, 1)
        val headerLines = if (header.isEmpty()) 0 else 1
        var height = MARGIN_IMG * 2f + (lines.size + headerLines) * lineHeight
        if (height > MAX_IMAGE_H) {
            val k = MAX_IMAGE_H / height
            cell *= k
            lineHeight *= k
            height = MARGIN_IMG * 2f + (lines.size + headerLines) * lineHeight
        }
        val bmp = try {
            Bitmap.createBitmap(IMAGE_W, height.toInt().coerceAtLeast(64), Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            return Outcome.Fail("图片太大，内存放不下（可以试试先导出 PDF）")
        }
        try {
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            val paint = gridPaint(cell, Color.BLACK)
            var y = MARGIN_IMG + lineHeight * 0.78f
            if (header.isNotEmpty()) {
                canvas.drawText(header, MARGIN_IMG, y, paint)
                y += lineHeight
            }
            for (line in lines) {
                drawGridLine(canvas, line, MARGIN_IMG, y, cell, paint)
                y += lineHeight
            }
            FileOutputStream(file).use { out ->
                if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("系统没有把这张图压缩成功")
                }
            }
        } catch (e: Exception) {
            runCatching { file.delete() }
            bmp.recycle()
            return Outcome.Fail(describe(e))
        }
        bmp.recycle()
        return Outcome.Ok(file, "图片")
    }

    // ------------------------------------------------------------------ 课表图

    /** 一周课表画成一张 PNG（七列网格 + 彩色课块 + 页脚说明）。 */
    fun writeTimetableImage(
        ctx: Context,
        courses: List<Course>,
        rule: TimeEngine.TimeRule,
        week: Int,
        title: String,
        subtitle: String,
        footer: String,
        todayDay: Int
    ): Outcome {
        val plan = TimetableImage.plan(
            courses = courses,
            rule = rule,
            week = week,
            title = title,
            subtitle = subtitle,
            footer = footer,
            todayDay = todayDay
        )
        val file = unique(exportDir(ctx), ExportPages.fileName(title, stamp(), "png"))
        val bmp = try {
            Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            return Outcome.Fail("课表图太大，内存放不下")
        }
        try {
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            for (op in plan.ops) {
                when (op) {
                    is TimetableImage.Op.Fill -> {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = op.color }
                        val r = RectF(op.rect.left, op.rect.top, op.rect.right, op.rect.bottom)
                        if (op.radius > 0f) canvas.drawRoundRect(r, op.radius, op.radius, p)
                        else canvas.drawRect(r, p)
                    }
                    is TimetableImage.Op.Stroke -> {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = op.color
                            style = Paint.Style.STROKE
                            strokeWidth = op.width.coerceAtLeast(0.6f)
                        }
                        canvas.drawRect(
                            RectF(op.rect.left, op.rect.top, op.rect.right, op.rect.bottom),
                            p
                        )
                    }
                    is TimetableImage.Op.Text -> {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = op.color
                            textSize = op.size
                            typeface = if (op.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                        }
                        val x = if (op.centered) op.x - p.measureText(op.text) / 2f else op.x
                        if (op.maxWidth > 0f) {
                            val save = canvas.save()
                            canvas.clipRect(x, op.y - op.size, x + op.maxWidth, op.y + op.size * 0.4f)
                            canvas.drawText(op.text, x, op.y, p)
                            canvas.restoreToCount(save)
                        } else {
                            canvas.drawText(op.text, x, op.y, p)
                        }
                    }
                }
            }
            FileOutputStream(file).use { out ->
                if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("系统没有把这张图压缩成功")
                }
            }
        } catch (e: Exception) {
            runCatching { file.delete() }
            bmp.recycle()
            return Outcome.Fail(describe(e))
        }
        bmp.recycle()
        return Outcome.Ok(file, "课表图片")
    }

    // ------------------------------------------------------------------ 分享

    /**
     * 分享用的 Intent。
     *
     * 走 [FileProvider]：Android 7 起把 `file://` 交给别的应用会直接抛
     * `FileUriExposedException`。authority 是 `${applicationId}.files`，
     * 与清单里的 provider 必须一致。
     *
     * 返回 null 表示这个文件不在 FileProvider 的白名单里（不该发生，
     * 但真发生了要如实说「分享不出去」，而不是崩掉）。
     */
    fun shareIntent(ctx: Context, file: File, mime: String): Intent? {
        if (!file.exists()) return null
        return try {
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Intent.createChooser(send, "分享到").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
            null
        }
    }

    /** 文件大小的中文写法（分享面板旁边给用户看一眼「导出了多大」）。 */
    fun sizeText(bytes: Long): String = when {
        bytes <= 0L -> "0 B"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    }

    // ------------------------------------------------------------------ 内部

    private const val PAGE_W = 595f
    private const val PAGE_H = 842f
    private const val MARGIN = 36f
    private const val IMAGE_W = 1240
    private const val MARGIN_IMG = 44f
    private const val MAX_IMAGE_H = 12000f

    /**
     * 等宽字的画笔。
     *
     * 字号不是拍脑袋定的：先量一次 `0` 的宽度，再按「一个半角字宽 = 一格」
     * 反推字号。不同设备的等宽字体度量不一样（有的 0.6em、有的 0.55em），
     * 写死字号会让表格在别的机器上错位半个字。
     */
    private fun gridPaint(cell: Float, color: Int): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            this.color = color
            textSize = 10f
        }
        val adv = p.measureText("0")
        p.textSize = if (adv > 0.1f) 10f * cell / adv else cell * 1.6f
        return p
    }

    /**
     * 按「格子」逐字画一行。
     *
     * 为什么不整行一次 `drawText`：整行交给系统排版时，中文会走字体回退，
     * 一个汉字占的宽度未必是半角的两倍，表格的竖线于是对不齐。逐字放到
     * 预先算好的格子上，无论落到哪个字体，列都对得上。
     */
    private fun drawGridLine(canvas: Canvas, line: String, x0: Float, baseline: Float, cell: Float, paint: Paint) {
        var col = 0
        for (ch in line) {
            val w = ExportLayout.charWidth(ch)
            if (w <= 0) continue
            canvas.drawText(ch.toString(), x0 + col * cell, baseline, paint)
            col += w
            if (col > ExportPages.WIDTH) break
        }
    }

    private fun describe(e: Throwable): String {
        val m = e.message?.trim().orEmpty()
        return when {
            m.isNotEmpty() -> m
            e is OutOfMemoryError -> "内存不够"
            else -> e.javaClass.simpleName
        }
    }
}
