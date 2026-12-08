package com.haut.assistant.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.io.File
import java.io.FileOutputStream

/**
 * 把 [ExtraImages] 排好的 [ExtraImages.Plan] 画成一张 PNG，并落到
 * `filesDir/exports`（[ExportWriter.exportDir]，也就是 `res/xml/file_paths.xml`
 * 里 FileProvider 唯一借出的那个目录）。
 *
 * ## 为什么单独一个文件
 *
 * [ExportWriter] 里那套「画计划」的代码只认 [TimetableImage.Op]，而成绩单 / 教务页 /
 * 柱状图需要表格行底色、跨列补齐、柱子这些它没有的东西。所以这里**照
 * `ExportWriter.writeTimetableImage` 的做法另写一套**（同样的 OOM 处理、同样的
 * `compress(PNG, 100)` 与失败回滚），而不是去改那个文件里别人正在用的公开函数。
 *
 * ## 落盘位置一律说实话
 *
 * 导出成功的提示里**永远带上 `file.name` 与 `file.parentFile`**，因为文件不在相册、
 * 也不在「下载」里，而在 App 自己的目录下 —— 说「已导出到相册」就是撒谎。
 * 分享面板能不能叫起来是另一件事：叫不起来也必须把那句话说完。
 */
object ExtraWriter {

    /** 图上最多画多宽。与 [ExtraImages.WIDTH] 一致，超过 1440 的图会被微信压。 */
    const val MAX_TRANSFER_WIDTH = 1440

    sealed interface Outcome {
        data class Ok(val file: File, val what: String) : Outcome
        data class Fail(val message: String) : Outcome
    }

    /**
     * 把计划画成 PNG。
     *
     * @param baseName 文件名主干（`ExportPages.fileName` 会再拼上时间戳与 `.png`）
     * @param what 人话名字，例如「成绩单图片」，成功时原样回给用户
     */
    fun write(ctx: Context, plan: ExtraImages.Plan, baseName: String, what: String): Outcome {
        if (plan.ops.isEmpty()) {
            return Outcome.Fail("这张图上没有任何内容，没有生成文件。")
        }
        if (plan.width > MAX_TRANSFER_WIDTH) {
            return Outcome.Fail(
                "这张图宽 ${plan.width} 像素，超过了 $MAX_TRANSFER_WIDTH，" +
                    "发出去会被压缩，所以没有生成。"
            )
        }
        val dir = ExportWriter.exportDir(ctx)
        val file = unique(dir, ExportPages.fileName(baseName, ExportWriter.stamp(), "png"))
        val bmp = try {
            Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            return Outcome.Fail("这张图太大（${plan.width}×${plan.height}），内存放不下。")
        }
        try {
            draw(Canvas(bmp), plan)
            FileOutputStream(file).use { out ->
                if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("系统没有把这张图压缩成功")
                }
            }
            return Outcome.Ok(file, what)
        } catch (e: Exception) {
            // 半截文件比没有文件更糟：用户点开会看到一张白图
            runCatching { file.delete() }
            return Outcome.Fail(describe(e))
        } finally {
            bmp.recycle()
        }
    }

    /**
     * 生成并分享。**文件的去处与 `name` 由调用方拼进提示里** —— 这里只回
     * 「分享面板叫起来了没有」，不谎报落盘位置。
     */
    fun share(ctx: Context, file: File): String? {
        val intent = ExportWriter.shareIntent(ctx, file, ExportWriter.MIME_PNG)
        if (intent == null) return "系统没有打开分享面板，文件还在本机。"
        return try {
            ctx.startActivity(intent)
            null
        } catch (e: Exception) {
            "没能打开分享面板，文件还在本机。"
        }
    }

    /** 文件现在在哪。**这就是给用户看的落盘位置**，不许改写成「相册」。 */
    fun where(file: File): String {
        val dir = file.parentFile?.absolutePath ?: "本机"
        if (file.name.isBlank()) return dir
        return "$dir${File.separator}${file.name}"
    }

    // ------------------------------------------------------------------ 画

    private fun draw(canvas: Canvas, plan: ExtraImages.Plan) {
        canvas.drawColor(WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (op in plan.ops) {
            when (op) {
                is ExtraImages.Op.Fill -> {
                    paint.style = Paint.Style.FILL
                    paint.color = op.color
                    val r = RectF(op.rect.left, op.rect.top, op.rect.right, op.rect.bottom)
                    if (op.radius > 0f) {
                        canvas.drawRoundRect(r, op.radius, op.radius, paint)
                    } else {
                        canvas.drawRect(r, paint)
                    }
                }

                is ExtraImages.Op.Stroke -> {
                    paint.style = Paint.Style.STROKE
                    paint.color = op.color
                    paint.strokeWidth = op.width.coerceAtLeast(0.6f)
                    canvas.drawLine(op.a.x, op.a.y, op.b.x, op.b.y, paint)
                }

                is ExtraImages.Op.Text -> {
                    paint.style = Paint.Style.FILL
                    paint.color = op.color
                    paint.textSize = op.size
                    paint.typeface = if (op.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    // 内容特别多时长图会很高，标题的基线有可能被算到 0 以上：
                    // 夹一下，宁可贴顶也不画到画布外面去
                    val y = op.y.coerceAtLeast(op.size * 0.7f)
                    val x = when (op.align) {
                        ExtraImages.ALIGN_CENTER -> op.x - paint.measureText(op.text) / 2f
                        ExtraImages.ALIGN_RIGHT -> op.x - paint.measureText(op.text)
                        else -> op.x
                    }
                    if (op.maxWidth > 0f) {
                        val clip = canvas.save()
                        canvas.clipRect(x, y - op.size, x + op.maxWidth, y + op.size * 0.5f)
                        canvas.drawText(op.text, x, y, paint)
                        canvas.restoreToCount(clip)
                    } else {
                        canvas.drawText(op.text, x, y, paint)
                    }
                }

                is ExtraImages.Op.Bar -> {
                    paint.style = Paint.Style.FILL
                    paint.color = op.color
                    val top = op.top
                    val bottom = op.bottom.coerceAtLeast(top + 2f)
                    canvas.drawRect(op.left, top, op.right, bottom, paint)
                    paint.typeface = Typeface.DEFAULT_BOLD
                    paint.color = op.color
                    paint.textSize = op.valueSize
                    canvas.drawText(
                        op.valueText,
                        op.right,
                        (top - 6f).coerceAtLeast(op.valueSize),
                        paint
                    )
                    paint.typeface = Typeface.DEFAULT
                    paint.color = SUB_INK
                    paint.textSize = op.labelSize
                    canvas.drawText(op.label, (op.left + op.right) / 2f, bottom + op.labelSize, paint)
                }
            }
        }
    }

    /** 同名不覆盖：同一分钟里连点两次会得到 `…-2.png`。 */
    private fun unique(dir: File, name: String): File {
        val first = File(dir, name)
        if (!first.exists()) return first
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        for (i in 2..200) {
            val c = File(dir, "$base-$i$ext")
            if (!c.exists()) return c
        }
        return File(dir, "$base-${System.currentTimeMillis()}$ext")
    }

    private fun describe(e: Throwable): String {
        val msg = e.message?.trim().orEmpty()
        val name = e.javaClass.simpleName
        return if (msg.isEmpty()) "导出失败（$name）" else "导出失败：$msg"
    }

    private val WHITE = 0xFFFFFFFF.toInt()
    private val SUB_INK = 0xFF475569.toInt()
}
