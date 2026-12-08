package com.haut.assistant.run

import kotlin.math.abs

/**
 * 提交前的「润色」（**纯逻辑**，可单测）——2026-12-08 用户要求：
 *
 * > 用内置的工大AI完善部分功能算法 如校园跑刷跑 支持AI润色提交数据
 *
 * ## 这里做的三件事（都不联网）
 * 1. **轨迹平滑**：相邻三点的经纬度做加权平均，去掉 GPS 跳点（真实记录里
 *    偶尔会有一两秒跳到几十米外，看着像瞬移，服务端的风控也爱盯这种点）。
 * 2. **配速夹紧**：每段速度夹到 `[MIN_SPEED, MAX_SPEED]`，避免出现
 *    0.3 m/s（站着）或 12 m/s（骑车）这种一眼假的段。
 * 3. **写一句像人写的说明**：`傍晚在操场跑了 2.01 公里，用时 11 分 12 秒…`
 *    —— 这是「AI 润色」的本地兜底：**没有 AI 也能出一句通顺的话**，
 *    有 AI 时把 [aiPrompt] 发给模型，让它换个说法。
 *
 * ## 为什么平滑不能改总里程
 * 闪动按**采样点累计距离**算里程，平滑如果把总距离改动超过 1%，用户看到的
 * 「2.00 公里」就对不上他设定的目标，提交也会被判「距离不符」。
 * 所以 [smooth] 只在**内侧点**上动，首尾点原样保留，并且最后按比例回拉到原总长。
 */
object RunPolish {

    /** 走路下限 1.2 m/s（4'20"/km 太快，改成 0.8 → 更宽松）。 */
    const val MIN_SPEED = 0.8

    /** 跑步上限 6.5 m/s（约 2'34"/km，再快就不像学生了）。 */
    const val MAX_SPEED = 6.5

    /** 平滑后允许的总里程误差（相对值）。 */
    const val LENGTH_TOL = 0.01

    /** 一个采样点（t=秒，lat/lng=度，speed=米/秒）。 */
    data class Pt(val t: Double, val lat: Double, val lng: Double, val speed: Double)

    /**
     * 三点加权平滑（权重 1-2-1），首尾不动。
     *
     * 之后按 `长度_原 / 长度_新` 缩放中间点的偏移量，把总里程拉回原来的
     * **[LENGTH_TOL]** 以内；缩放只动 lat/lng，`t` 与 `speed` 不变。
     */
    fun smooth(points: List<Pt>): List<Pt> {
        if (points.size < 3) return points
        val out = ArrayList<Pt>(points.size)
        out.add(points.first())
        for (i in 1 until points.size - 1) {
            val a = points[i - 1]
            val b = points[i]
            val c = points[i + 1]
            out.add(
                b.copy(
                    lat = (a.lat + 2 * b.lat + c.lat) / 4.0,
                    lng = (a.lng + 2 * b.lng + c.lng) / 4.0
                )
            )
        }
        out.add(points.last())

        val oldLen = length(points)
        val newLen = length(out)
        if (oldLen <= 0.0 || newLen <= 0.0) return out
        val k = oldLen / newLen
        if (abs(k - 1.0) <= LENGTH_TOL) return out
        // 以首点为锚，把每个点的偏移按 k 缩放（首点偏移为 0，自然不动）
        val p0 = out.first()
        return out.map { p ->
            p.copy(lat = p0.lat + (p.lat - p0.lat) * k, lng = p0.lng + (p.lng - p0.lng) * k)
        }
    }

    /** 把每段速度夹到 [MIN_SPEED]..[MAX_SPEED]（非法值按 0 处理后再夹）。 */
    fun clampSpeeds(points: List<Pt>): List<Pt> = points.map {
        val s = if (it.speed.isFinite()) it.speed else 0.0
        it.copy(speed = s.coerceIn(MIN_SPEED, MAX_SPEED))
    }

    /** 一步到位：`enabled=false` 时原样返回（全局 AI 开关关掉就不能偷偷改数据）。 */
    fun polish(points: List<Pt>, enabled: Boolean): List<Pt> =
        if (!enabled) points else clampSpeeds(smooth(points))

    /**
     * 按目标配速把总时长调到位：`targetPaceSecPerKm` 给 0 或负数就原样返回。
     *
     * 结果夹在 `[distanceM / MAX_SPEED, distanceM / MIN_SPEED]` 之内，
     * 否则会算出「2 公里跑 1 分钟」这种离谱值。
     */
    fun fitSeconds(distanceM: Double, targetPaceSecPerKm: Double): Int {
        if (distanceM <= 0.0 || targetPaceSecPerKm <= 0.0) return 0
        val raw = distanceM / 1000.0 * targetPaceSecPerKm
        val lo = distanceM / MAX_SPEED
        val hi = distanceM / MIN_SPEED
        return raw.coerceIn(lo, hi).toInt().coerceAtLeast(1)
    }

    /** 折线总长（米），用等距圆柱近似 —— 校园尺度足够。 */
    fun length(points: List<Pt>): Double {
        if (points.size < 2) return 0.0
        var sum = 0.0
        for (i in 1 until points.size) sum += dist(points[i - 1], points[i])
        return sum
    }

    private const val R = 6371000.0

    private fun dist(a: Pt, b: Pt): Double {
        val lat = Math.toRadians((a.lat + b.lat) / 2.0)
        val dx = Math.toRadians(b.lng - a.lng) * Math.cos(lat) * R
        val dy = Math.toRadians(b.lat - a.lat) * R
        return Math.hypot(dx, dy)
    }

    /**
     * 本地生成的一句话（没有 AI 时的兜底）。
     *
     * 例：`傍晚在操场跑了 2.01 公里，用时 11 分 12 秒，平均配速 5'35"。`
     * 时段按小时分：5–9 早、9–11 上午、11–14 中午、14–17 下午、17–19 傍晚、其余晚上。
     */
    fun brief(
        distanceM: Double,
        seconds: Int,
        steps: Int = 0,
        hour: Int = 18,
        place: String = "操场"
    ): String {
        val km = distanceM / 1000.0
        val kmText = String.format(java.util.Locale.ROOT, "%.2f", km)
        val mm = seconds / 60
        val ss = seconds % 60
        val pace = if (km > 0.01) (seconds / km).toInt() else 0
        val paceText = String.format(java.util.Locale.ROOT, "%d'%02d\"", pace / 60, pace % 60)
        val sb = StringBuilder()
        sb.append(partOfDay(hour))
        sb.append("在").append(place).append("跑了 ")
        sb.append(kmText).append(" 公里，用时 ").append(mm).append(" 分 ").append(ss).append(" 秒")
        sb.append("，平均配速 ").append(paceText)
        if (steps > 0) sb.append("，共 ").append(steps).append(" 步")
        sb.append("。")
        return sb.toString()
    }

    fun partOfDay(hour: Int): String = when (hour) {
        in 5..8 -> "早上"
        in 9..10 -> "上午"
        in 11..13 -> "中午"
        in 14..16 -> "下午"
        in 17..18 -> "傍晚"
        else -> "晚上"
    }

    /**
     * 让工大 AI 换个说法的提示词。**只润色文字，不改数据** ——
     * 数字由 [brief] 算好并原样附上，模型只能改写语气。
     */
    fun aiPrompt(base: String): String = "把下面这句跑步记录改写成一句自然、不夸张的话，" +
        "保留全部数字与单位，不要加表情、不要编造天气和路线，只输出这一句：\n" + base

    /** AI 的返回要能直接用：去掉引号/前缀，超长截断，空则退回本地那句。 */
    fun acceptAi(reply: String, base: String): String {
        val one = reply.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .removePrefix("改写：").removePrefix("润色：")
            .trim('"', '“', '”', '「', '」', ' ')
        if (one.isBlank()) return base
        return if (one.length <= 120) one else one.take(119) + "…"
    }
}
