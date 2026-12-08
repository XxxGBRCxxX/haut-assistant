package com.haut.assistant.ai

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow

/**
 * **绘图规格**（2026-12-02 用户要求「增加绘图功能」）。
 *
 * ## 为什么不是「AI 画图」
 * DeepSeek 与 Android API 都给不出扩散模型；本机也没有在线的图像生成接口。
 * 能做的是**把数据画成图**：柱状 / 折线 / 饼图 / 流程框图 / 文字海报 ——
 * 排版、坐标、配色全在本机算，输出 PNG。这也正是学生最常要的「画个图」。
 *
 * 这一层只管**几何与数值**（可单测、零 android 依赖）；真正落像素在 `DrawTool`（Canvas）。
 *
 * ## 数据格式（模型给什么）
 * ```json
 * {"kind":"bars","title":"各科成绩","labels":["高数","英语"],"values":[88,76]}
 * ```
 * `kind` 认 `bars` / `line` / `pie` / `flow`；`flow` 用 `steps`（字符串数组，画成一串方框）。
 */
object DrawSpec {

    enum class Kind { BARS, LINE, PIE, FLOW }

    /** 一张要画的图。 */
    data class Chart(
        val kind: Kind,
        val title: String,
        val labels: List<String>,
        val values: List<Double>,
        /** `flow` 用：每一步的文字。 */
        val steps: List<String> = emptyList()
    )

    fun kindOf(raw: String): Kind = when (raw.trim().lowercase()) {
        "line", "折线", "曲线" -> Kind.LINE
        "pie", "饼", "饼图", "环形" -> Kind.PIE
        "flow", "流程", "框图", "步骤" -> Kind.FLOW
        else -> Kind.BARS
    }

    /** 校验：画不了就回一句人话。 */
    fun validate(c: Chart): String? {
        when (c.kind) {
            Kind.FLOW -> {
                if (c.steps.isEmpty()) return "流程图要给出步骤（steps 数组）。"
                if (c.steps.size > 12) return "流程图最多 12 步，现在有 " + c.steps.size + " 步。"
            }
            else -> {
                if (c.labels.isEmpty() || c.values.isEmpty()) return "要画图得给 labels 与 values 两组数据。"
                if (c.labels.size != c.values.size) {
                    return "labels 有 " + c.labels.size + " 个、values 有 " + c.values.size +
                        " 个，对不上；每一项都要有一个数。"
                }
                if (c.values.size > 24) return "最多画 24 项，现在有 " + c.values.size + " 项（再多字就挤成一团了）。"
                if (c.kind == Kind.PIE && c.values.any { it < 0 }) return "饼图不能有负数。"
            }
        }
        return null
    }

    /**
     * 坐标轴的最大值：取「比数据大一点、又是整齐刻度」的那个数。
     *
     * 例：88 → 100，1320 → 1500，7 → 8。**全 0 时回 1**（不能除以 0）。
     */
    fun niceMax(values: List<Double>): Double {
        val m = values.maxOrNull() ?: 0.0
        if (m <= 0.0) return 1.0
        val exp = kotlin.math.floor(log10(m))
        val base = 10.0.pow(exp)
        val n = m / base
        val step = when {
            n <= 1.0 -> 1.0
            n <= 2.0 -> 2.0
            n <= 2.5 -> 2.5
            n <= 5.0 -> 5.0
            else -> 10.0
        }
        return step * base
    }

    /** 刻度线（4 段）的数值。 */
    fun ticks(max: Double, segments: Int = 4): List<Double> {
        val n = segments.coerceIn(1, 10)
        return (0..n).map { max * it / n }
    }

    /** 数值 → 人话（整数字不显示小数点）。 */
    fun valueText(v: Double): String =
        if (abs(v - Math.round(v).toDouble()) < 1e-6) Math.round(v).toString()
        else String.format(java.util.Locale.US, "%.1f", v)

    /**
     * 柱子的矩形（相对于绘图区的比例，0–1）。
     *
     * @return 每一项 `(left, top, right, bottom)`，bottom 恒为 1（贴着横轴）
     */
    fun bars(values: List<Double>, max: Double, gapRatio: Double = 0.28): List<FloatArray> {
        if (values.isEmpty()) return emptyList()
        val n = values.size
        val slot = 1.0 / n
        val gap = slot * gapRatio.coerceIn(0.0, 0.6)
        val top = max.coerceAtLeast(1e-9)
        return values.mapIndexed { i, v ->
            val left = (slot * i + gap / 2).toFloat()
            val right = (slot * (i + 1) - gap / 2).toFloat()
            val h = (v / top).coerceIn(0.0, 1.0).toFloat()
            floatArrayOf(left, 1f - h, right, 1f)
        }
    }

    /** 折线的点（比例坐标）。 */
    fun linePoints(values: List<Double>, max: Double): List<Pair<Float, Float>> {
        if (values.isEmpty()) return emptyList()
        val n = values.size
        val top = max.coerceAtLeast(1e-9)
        return values.mapIndexed { i, v ->
            val x = if (n == 1) 0.5f else i.toFloat() / (n - 1)
            val y = 1f - (v / top).coerceIn(0.0, 1.0).toFloat()
            x to y
        }
    }

    /**
     * 饼图的扇区：起止角（度，0° = 12 点方向、顺时针）。
     *
     * 全 0 时回空表（画不出来就直说，不画一圈灰）。
     */
    fun pieSlices(values: List<Double>): List<FloatArray> {
        val total = values.filter { it > 0 }.sum()
        if (total <= 0) return emptyList()
        var acc = 0.0
        return values.map { v ->
            val start = acc / total * 360.0
            acc += v.coerceAtLeast(0.0)
            val end = acc / total * 360.0
            floatArrayOf(start.toFloat(), end.toFloat())
        }
    }

    /** 百分比文字（饼图标注用）。 */
    fun percentText(v: Double, values: List<Double>): String {
        val total = values.sum()
        if (total <= 0) return "0%"
        return (v / total * 100).toInt().toString() + "%"
    }

    /** 流程图每块的位置（比例坐标：x, y, w, h）。一步一行，太多就两列。 */
    fun flowBoxes(n: Int): List<FloatArray> {
        if (n <= 0) return emptyList()
        val rows = ceil(n / 2.0).toInt()
        val out = ArrayList<FloatArray>(n)
        for (i in 0 until n) {
            val r = i / 2
            val c = i % 2
            val h = 1f / rows
            val w = if (n == 1) 1f else 0.46f
            val x = if (n == 1) 0f else c * 0.54f
            out.add(floatArrayOf(x, r * h + h * 0.12f, w, h * 0.76f))
        }
        return out
    }

    /**
     * 文件名（`charts/成绩.png` 这种；带时间戳避免覆盖）。
     */
    fun fileName(title: String, kind: Kind, stamp: String): String {
        val base = title.trim().ifBlank { "图" }
            .map { ch -> if (ch in "\\/:*?\"<>|" || ch.code < 0x20) '_' else ch }
            .joinToString("").take(20)
        val tag = when (kind) {
            Kind.BARS -> "柱状图"
            Kind.LINE -> "折线图"
            Kind.PIE -> "饼图"
            Kind.FLOW -> "流程图"
        }
        return base + "-" + tag + "-" + stamp + ".png"
    }
}
