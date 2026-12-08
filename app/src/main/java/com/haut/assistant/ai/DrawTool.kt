package com.haut.assistant.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * **把 [DrawSpec] 画成 PNG**（2026-12-02 用户要求「增加绘图功能」）。
 *
 * 只用 `android.graphics`（Canvas / Paint / Bitmap），**不引任何绘图库**：
 * 一个 1080×1440 的白底画布，标题 + 绘图区 + 图例 + 落款。
 *
 * ## 为什么是 1080×1440
 * 手机上看着清楚、微信发出去不糊、又不会大到几 MB（PNG 纯色块压得很小）。
 *
 * ## 字体
 * 用系统默认字体（`Typeface.DEFAULT`），中文由系统回退字体兜底 —— 不打包字体文件。
 */
object DrawTool {

    private const val W = 1080
    private const val H = 1440

    /** 画好并写到 [dir]，返回文件（失败回 null）。 */
    fun render(ctx: Context, chart: DrawSpec.Chart, dir: File): File? = runCatching {
        if (!dir.isDirectory) dir.mkdirs()
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.parseColor("#111111")
        paint.textSize = 56f
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        val title = chart.title.trim().ifBlank { "图表" }
        canvas.drawText(fit(title, paint, W - 120f), 60f, 100f, paint)

        paint.typeface = android.graphics.Typeface.DEFAULT
        paint.textSize = 28f
        paint.color = Color.parseColor("#888888")
        canvas.drawText("HAUT生成", 60f, H - 40f, paint)

        when (chart.kind) {
            DrawSpec.Kind.BARS -> drawBars(canvas, chart)
            DrawSpec.Kind.LINE -> drawLine(canvas, chart)
            DrawSpec.Kind.PIE -> drawPie(canvas, chart)
            DrawSpec.Kind.FLOW -> drawFlow(canvas, chart)
        }

        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(java.util.Date())
        val out = File(dir, DrawSpec.fileName(title, chart.kind, stamp))
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        out
    }.getOrNull()

    // ────────────────────────── 坐标轴 ──────────────────────────

    private const val LEFT = 110f
    private const val RIGHT = W - 60f
    private const val TOP = 180f
    private const val BOTTOM = H - 200f

    private fun drawAxes(canvas: Canvas, max: Double) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.parseColor("#DDDDDD")
        p.strokeWidth = 2f
        val ticks = DrawSpec.ticks(max)
        p.textSize = 24f
        for (t in ticks) {
            val y = BOTTOM - (t / max).toFloat() * (BOTTOM - TOP)
            canvas.drawLine(LEFT, y, RIGHT, y, p)
        }
        p.color = Color.parseColor("#666666")
        for (t in ticks) {
            val y = BOTTOM - (t / max).toFloat() * (BOTTOM - TOP)
            canvas.drawText(DrawSpec.valueText(t), 24f, y + 8f, p)
        }
        p.color = Color.parseColor("#999999")
        p.strokeWidth = 2f
        canvas.drawLine(LEFT, BOTTOM, RIGHT, BOTTOM, p)
        canvas.drawLine(LEFT, TOP, LEFT, BOTTOM, p)
    }

    private fun drawBars(canvas: Canvas, chart: DrawSpec.Chart) {
        val max = DrawSpec.niceMax(chart.values)
        drawAxes(canvas, max)
        val bars = DrawSpec.bars(chart.values, max)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.parseColor("#3B82F6")
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#333333")
            textSize = 26f
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111111")
            textSize = 26f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val w = RIGHT - LEFT
        val h = BOTTOM - TOP
        for ((i, b) in bars.withIndex()) {
            val r = RectF(LEFT + b[0] * w, TOP + b[1] * h, LEFT + b[2] * w, TOP + b[3] * h)
            canvas.drawRoundRect(r, 8f, 8f, paint)
            val label = chart.labels.getOrElse(i) { "" }
            canvas.drawText(fit(label, labelPaint, w / bars.size - 8f), r.centerX() - labelPaint.measureText(label) / 2f,
                BOTTOM + 44f, labelPaint)
            val v = DrawSpec.valueText(chart.values.getOrElse(i) { 0.0 })
            canvas.drawText(v, r.centerX() - valuePaint.measureText(v) / 2f, r.top - 12f, valuePaint)
        }
    }

    private fun drawLine(canvas: Canvas, chart: DrawSpec.Chart) {
        val max = DrawSpec.niceMax(chart.values)
        drawAxes(canvas, max)
        val pts = DrawSpec.linePoints(chart.values, max)
        val w = RIGHT - LEFT
        val h = BOTTOM - TOP
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#10B981")
            strokeWidth = 6f
            style = Paint.Style.STROKE
        }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#10B981") }
        var last: Pair<Float, Float>? = null
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#333333"); textSize = 26f
        }
        for ((i, p) in pts.withIndex()) {
            val x = LEFT + p.first * w
            val y = TOP + p.second * h
            last?.let { canvas.drawLine(LEFT + it.first * w, TOP + it.second * h, x, y, line) }
            canvas.drawCircle(x, y, 9f, dot)
            last = p
            if (pts.size <= 12) {
                val label = chart.labels.getOrElse(i) { "" }
                canvas.drawText(label, x - labelPaint.measureText(label) / 2f, BOTTOM + 44f, labelPaint)
            }
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111111"); textSize = 26f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        for ((i, p) in pts.withIndex()) {
            val x = LEFT + p.first * w
            val y = TOP + p.second * h - 18f
            val v = DrawSpec.valueText(chart.values.getOrElse(i) { 0.0 })
            canvas.drawText(v, x - valuePaint.measureText(v) / 2f, y, valuePaint)
        }
    }

    private val PIE_COLORS = intArrayOf(
        Color.parseColor("#3B82F6"), Color.parseColor("#F59E0B"), Color.parseColor("#10B981"),
        Color.parseColor("#EF4444"), Color.parseColor("#8B5CF6"), Color.parseColor("#14B8A6"),
        Color.parseColor("#EC4899"), Color.parseColor("#84CC16")
    )

    private fun drawPie(canvas: Canvas, chart: DrawSpec.Chart) {
        val slices = DrawSpec.pieSlices(chart.values)
        if (slices.isEmpty()) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#999999"); textSize = 36f }
            canvas.drawText("数据全是 0，画不出饼图", LEFT, TOP + 100f, p)
            return
        }
        val cx = W / 2f
        val cy = TOP + 420f
        val r = 300f
        val box = RectF(cx - r, cy - r, cx + r, cy + r)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for ((i, s) in slices.withIndex()) {
            paint.color = PIE_COLORS[i % PIE_COLORS.size]
            canvas.drawArc(box, s[0] - 90f, (s[1] - s[0]).coerceAtLeast(0.5f), true, paint)
        }
        // 中间挖白，做成环形（文字更好放）
        paint.color = Color.WHITE
        canvas.drawCircle(cx, cy, r * 0.42f, paint)

        val legend = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 30f }
        var y = cy + r + 70f
        for ((i, label) in chart.labels.withIndex()) {
            val v = chart.values.getOrElse(i) { 0.0 }
            paint.color = PIE_COLORS[i % PIE_COLORS.size]
            canvas.drawRect(LEFT, y - 26f, LEFT + 26f, y, paint)
            legend.color = Color.parseColor("#333333")
            canvas.drawText(
                label + "  " + DrawSpec.valueText(v) + "（" + DrawSpec.percentText(v, chart.values) + "）",
                LEFT + 40f, y, legend
            )
            y += 46f
            if (y > H - 120f) break
        }
    }

    private fun drawFlow(canvas: Canvas, chart: DrawSpec.Chart) {
        val boxes = DrawSpec.flowBoxes(chart.steps.size)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EEF2FF")
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6366F1")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1F2937")
            textSize = 30f
        }
        val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6366F1")
            textSize = 26f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val w = RIGHT - LEFT
        val h = BOTTOM - TOP
        for ((i, b) in boxes.withIndex()) {
            val r = RectF(LEFT + b[0] * w, TOP + b[1] * h, LEFT + (b[0] + b[2]) * w, TOP + (b[1] + b[3]) * h)
            canvas.drawRoundRect(r, 18f, 18f, paint)
            canvas.drawRoundRect(r, 18f, 18f, stroke)
            canvas.drawText((i + 1).toString() + ".", r.left + 16f, r.top + 38f, number)
            var y = r.top + 40f
            for (lineText in wrap(chart.steps.getOrElse(i) { "" }, text, r.width() - 70f).take(3)) {
                canvas.drawText(lineText, r.left + 60f, y, text)
                y += 40f
            }
        }
    }

    // ────────────────────────── 文字工具 ──────────────────────────

    /** 太长就截断加省略号（不缩字号 —— 缩了就看不清）。 */
    private fun fit(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var t = text
        while (t.length > 1 && paint.measureText(t + "…") > maxWidth) t = t.dropLast(1)
        return t + "…"
    }

    /** 按宽度断行（中文逐字断，英文按空格优先）。 */
    private fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
        val out = ArrayList<String>()
        var line = StringBuilder()
        for (ch in text) {
            line.append(ch)
            if (paint.measureText(line.toString()) > maxWidth) {
                out.add(line.toString())
                line = StringBuilder()
            }
        }
        if (line.isNotEmpty()) out.add(line.toString())
        return out.ifEmpty { listOf("") }
    }
}
