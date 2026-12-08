package com.haut.assistant.ai

import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.haut.assistant.data.prefs.Prefs
import java.io.File

/**
 * **给 AI 的办公能力**（2026-12-01 用户要求：Word / Excel / PPT 编辑 + Word↔PDF）。
 *
 * ## 能做的（都是真的，不吹）
 * - `office.new{kind,name}`：建一个空的 docx / xlsx / pptx；
 * - `office.doc{name,title,lines}`：把若干行写进 docx（`# ` 开头的行当标题）；
 * - `office.sheet{name,rows}`：二维数据写进 xlsx（第一行当表头，制表符或数组都收）；
 * - `office.slides{name,slides}`：每页「标题 + 项目符号」写进 pptx；
 * - `office.read{name}`：把 docx/xlsx/pptx 里的**文字**读出来（取不到格式）；
 * - `office.toPdf{name}`：把上面三种的文字**排成 PDF**（A4、自动换行、自动分页）。
 *
 * ## 做不到的（写清在返回里，不装）
 * - 复杂排版：样式表、图片、页眉页脚、图表、合并单元格、批注 —— **一律不支持**；
 * - **PDF → Word 不真做**：Android 没有 PDF 取字接口（`PdfRenderer` 只能渲染成图），
 *   本机也没有 OCR 引擎。所以 `office.toWord` 只会失败并说明；想要的话得把页面图交给
 *   AI 读（视觉模型），那条路依赖学校那套支不支持看图，**不能保证**。
 */
object OfficeTools {

    /** 输出目录：优先工作区（用户自己的目录），没选就用应用外部文件目录。 */
    fun outDir(ctx: Context): File {
        val ws = Prefs.agentWorkspaceUri(ctx)
        if (ws.isNotBlank()) {
            val real = runCatching { com.haut.assistant.ai.Workspace.realPathOf(ctx, ws) }.getOrNull()
            if (!real.isNullOrBlank()) {
                val f = File(real)
                if (f.isDirectory || f.mkdirs()) return f
            }
        }
        return File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "office").apply { mkdirs() }
    }

    /** 名字补扩展名（`报告` + docx → `报告.docx`）。 */
    fun withExt(name: String, ext: String): String {
        val safe = AiText.safeFileName(name, ext)
        return if (safe.endsWith("." + ext, true)) safe else safe.substringBeforeLast('.', safe) + "." + ext
    }

    fun newEmpty(ctx: Context, kind: String, name: String): AgentTools.Result {
        val ext = when (kind.lowercase()) {
            "docx", "word", "文档" -> "docx"
            "xlsx", "excel", "表格" -> "xlsx"
            "pptx", "ppt", "幻灯片", "演示" -> "pptx"
            else -> return AgentTools.Result(false, "kind 只能是 docx / xlsx / pptx")
        }
        val f = File(outDir(ctx), withExt(name.ifBlank { "新建文档" }, ext))
        val ok = when (ext) {
            "docx" -> OfficeCore.writeDocx(f, listOf(OfficeCore.Para("（空文档，用 office.doc 写入内容）")))
            "xlsx" -> OfficeCore.writeXlsx(f, listOf(listOf("A1", "B1")))
            else -> OfficeCore.writePptx(f, listOf(OfficeCore.Slide("新建演示", listOf("用 office.slides 写入内容"))))
        }
        return if (ok) AgentTools.Result(true, "已新建：" + f.absolutePath)
        else AgentTools.Result(false, "建不出来（目录不可写？）：" + f.absolutePath)
    }

    fun writeDoc(ctx: Context, name: String, title: String, lines: List<String>): AgentTools.Result {
        if (lines.isEmpty()) return AgentTools.Result(false, "要写什么？给 lines（一行一段）")
        val f = File(outDir(ctx), withExt(name.ifBlank { "文档" }, "docx"))
        val paras = lines.map { l ->
            val t = l.trim()
            if (t.startsWith("#")) OfficeCore.Para(t.trimStart('#', ' '), heading = true) else OfficeCore.Para(t)
        }
        if (!OfficeCore.writeDocx(f, paras, title)) {
            return AgentTools.Result(false, "写不进去（目录不可写？）：" + f.absolutePath)
        }
        return AgentTools.Result(
            true,
            "已写入 " + lines.size + " 段：" + f.absolutePath +
                "\n（只支持纯文字段落与「# 标题」；样式、图片、页眉页脚做不了）"
        )
    }

    fun writeSheet(ctx: Context, name: String, rows: List<List<String>>, sheetName: String): AgentTools.Result {
        if (rows.isEmpty()) return AgentTools.Result(false, "要写什么？给 rows（二维数组）")
        val f = File(outDir(ctx), withExt(name.ifBlank { "表格" }, "xlsx"))
        if (!OfficeCore.writeXlsx(f, rows, sheetName.ifBlank { "Sheet1" })) {
            return AgentTools.Result(false, "写不进去（目录不可写？）：" + f.absolutePath)
        }
        return AgentTools.Result(
            true,
            "已写入 " + rows.size + " 行 × " + (rows.maxOfOrNull { it.size } ?: 0) + " 列：" + f.absolutePath +
                "\n（全部按文本写；公式、合并单元格、样式做不了）"
        )
    }

    fun writeSlides(ctx: Context, name: String, slides: List<OfficeCore.Slide>, title: String): AgentTools.Result {
        if (slides.isEmpty()) return AgentTools.Result(false, "要讲什么？给 slides（每页一个标题 + 几条要点）")
        val f = File(outDir(ctx), withExt(name.ifBlank { "演示" }, "pptx"))
        if (!OfficeCore.writePptx(f, slides, title)) {
            return AgentTools.Result(false, "写不进去（目录不可写？）：" + f.absolutePath)
        }
        return AgentTools.Result(
            true,
            "已生成 " + slides.size + " 页：" + f.absolutePath +
                "\n（只有标题 + 项目符号；模板、图片、图表、动画做不了）"
        )
    }

    fun read(ctx: Context, path: String): AgentTools.Result {
        val f = File(path)
        if (!f.isFile) return AgentTools.Result(false, "没有这个文件：" + path)
        val ext = f.extension.lowercase()
        if (ext !in setOf("docx", "xlsx", "pptx")) {
            return AgentTools.Result(false, "只认 docx / xlsx / pptx（" + ext + " 读不了）")
        }
        val text = OfficeCore.readText(f)
        if (text.isBlank()) return AgentTools.Result(false, "没能取出文字（文件可能是空的，或者不是真的 Office 文件）")
        return AgentTools.Result(true, "《" + f.name + "》的文字（最多 6000 字）：\n" + text.take(6000))
    }

    /**
     * **把 Office 文档的文字排成 PDF**（Word→PDF 走这条）。
     *
     * 用 `android.graphics.pdf.PdfDocument`：A4 595×842pt、正文 11pt、左 40 上 50、行距 1.5 倍，
     * 到页底自动换页。**不还原原文档排版**（本来就是取文字重排），这一点在返回里写明。
     */
    fun toPdf(ctx: Context, path: String): AgentTools.Result {
        val src = File(path)
        if (!src.isFile) return AgentTools.Result(false, "没有这个文件：" + path)
        val text = OfficeCore.readText(src)
        if (text.isBlank()) return AgentTools.Result(false, "没能取出文字，转不了 PDF")
        val out = File(outDir(ctx), src.nameWithoutExtension + ".pdf")
        val ok = runCatching {
            val doc = PdfDocument()
            val paint = Paint().apply {
                textSize = 11f
                isAntiAlias = true
                color = android.graphics.Color.BLACK
            }
            val pageW = 595
            val pageH = 842
            val left = 40f
            val top = 50f
            val lineH = 17f
            val maxW = pageW - left * 2
            var pageNo = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            var canvas = page.canvas
            var y = top
            fun newPage() {
                doc.finishPage(page)
                pageNo++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
                canvas = page.canvas
                y = top
            }
            for (raw in text.split("\n")) {
                // 按宽度折行（中文按字符折，够用）
                var line = raw
                while (true) {
                    val cut = paint.breakText(line, true, maxW, null)
                    val piece = if (cut >= line.length) line else line.substring(0, cut)
                    if (y + lineH > pageH - 40) newPage()
                    canvas.drawText(piece, left, y, paint)
                    y += lineH
                    if (cut >= line.length) break
                    line = line.substring(cut)
                }
            }
            doc.finishPage(page)
            out.outputStream().use { doc.writeTo(it) }
            doc.close()
            out.isFile && out.length() > 0
        }.getOrDefault(false)
        return if (ok) AgentTools.Result(
            true,
            "已转成 PDF：" + out.absolutePath + "（" + (out.length() / 1024) + " KB）" +
                "\n注意：这是**按文字重排**的 PDF，不是原文档的原始排版。"
        ) else AgentTools.Result(false, "转 PDF 失败（写入不了或文件坏了）")
    }

    /** PDF → Word：**如实拒绝**，并给出可行的替代。 */
    fun pdfToDoc(): AgentTools.Result = AgentTools.Result(
        false,
        "PDF→Word 做不了：Android 没有从 PDF 取字的接口（PdfRenderer 只能把页面渲染成图片），" +
            "本机也没有离线 OCR。可行的替代：把 PDF 页面截成图片，让我看图转成文字（要学校那套支持看图，且不保证准确），" +
            "或者用电脑上的工具转一次。"
    )
}
