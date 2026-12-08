package com.haut.assistant.run

/**
 * **把「跑多远」拆成「跑几圈」**（2026-11-20 用户要求）。
 *
 * ## 为什么按圈拆
 * 真人跑操场不会每圈一模一样：第一圈热身慢、中段稳、最后一圈冲、末尾几百米走神。
 * 把整段当一个平均数交上去，步频曲线就是一条直线 —— 官方记录里那条曲线是有起伏的。
 * 所以要让用户能**单独给每一圈设步频/步幅/热量**，不设的就按整体参数加抖动。
 *
 * ## 拆法（与用户给的例子逐字对应）
 * ```
 * 目标 2000 米 / 操场 400 米 → 第1圈 第2圈 第3圈 第4圈 第5圈          （整除）
 * 目标 1800 米 / 操场 400 米 → 第1圈 第2圈 第3圈 第4圈 最后200米      （有余数）
 * 目标 2005 米 / 操场 400 米 → 第1圈 … 第5圈 最后5米                 （余数很小）
 * ```
 *
 * 余数 **小于 20 米**时**不单列一段** —— 那是 GPS 噪声量级，单列一个「最后 5 米」
 * 既没意义又让标签挤成一排。
 *
 * ## 边界
 * - 操场长度 ≤ 0 或目标 ≤ 0 → 回空表（调用方不要画标签栏）；
 * - 目标比一圈还短 → 只有一段「全程」，`isPartial = true`；
 * - 圈数上限 [MAX_LAPS]：再多标签栏点不过来，超出的并进最后一圈。
 */
object RunLapPlan {

    /** 太小的余数不单列（米）。 */
    const val MIN_TAIL_M = 20.0

    /** 最多拆几圈。 */
    const val MAX_LAPS = 12

    /**
     * 一圈（或末尾那一段）。
     *
     * @param index 从 0 起
     * @param distanceM 这一段多少米
     * @param label 标签文字（「第1圈」/「最后200米」/「全程」）
     * @param isPartial 是不是不足一圈的那一段
     */
    data class Lap(
        val index: Int,
        val distanceM: Double,
        val label: String,
        val isPartial: Boolean
    )

    /** 这一圈在整段里的起止距离（米），给「按圈分配步数」用。 */
    fun rangeOf(laps: List<Lap>, index: Int): Pair<Double, Double> {
        var from = 0.0
        for (i in 0 until index.coerceIn(0, laps.size - 1)) from += laps[i].distanceM
        val len = laps.getOrNull(index)?.distanceM ?: 0.0
        return from to (from + len)
    }

    /**
     * 拆圈。
     *
     * @param targetM 目标距离（米）
     * @param laneM 操场一圈多少米（400 标准跑道）
     */
    fun plan(targetM: Double, laneM: Double): List<Lap> {
        if (targetM <= 0.0 || laneM <= 0.0) return emptyList()
        // 目标还不到一圈：就一段
        if (targetM < laneM) {
            return listOf(
                Lap(
                    index = 0,
                    distanceM = targetM,
                    label = "全程" + Math.round(targetM) + "米",
                    isPartial = true
                )
            )
        }
        val full = (targetM / laneM).toInt()
        val rest = targetM - full * laneM
        val out = ArrayList<Lap>()
        val usable = minOf(full, MAX_LAPS)
        // **只有「圈数被 MAX_LAPS 截断」时**才把多出来的距离并进最后一圈。
        // 不能无条件并：1800/400 时 full=4、rest=200，如果这时也走「并进最后一圈」，
        // 第 4 圈会变成 600 米，再加尾段 200 米总共 2000 —— 平白多出 200 米（真 bug，
        // 单测 `每一段的起止距离能对上` 抓到的就是它）。
        val truncated = full > MAX_LAPS
        for (i in 0 until usable) {
            val len = if (truncated && i == usable - 1) targetM - (usable - 1) * laneM else laneM
            out.add(
                Lap(
                    index = i,
                    distanceM = len,
                    label = "第" + (i + 1) + "圈",
                    isPartial = false
                )
            )
        }
        if (rest >= MIN_TAIL_M && full < MAX_LAPS) {
            out.add(
                Lap(
                    index = out.size,
                    distanceM = rest,
                    label = "最后" + Math.round(rest) + "米",
                    isPartial = true
                )
            )
        } else if (rest > 0.0 && out.isNotEmpty()) {
            // **余数太小（< 20 米）就并进最后一圈，不能丢**。
            // 2005/400 = 5 圈余 5 米：单列一个「最后5米」标签挤得没法看，
            // 但直接扔掉的话 5 圈加起来只有 2000，目标 2005 就少了 5 米 ——
            // 服务端按 pois 重算距离时会对不上，那才是最麻烦的。
            val last = out.size - 1
            out[last] = out[last].copy(distanceM = out[last].distanceM + rest)
        }
        return out
    }

    /** 给人看的一行汇总，例如「5 圈 × 400 米（共 2000 米）」。 */
    fun summary(laps: List<Lap>, laneM: Double): String {
        if (laps.isEmpty()) return "还没算圈数"
        val full = laps.count { !it.isPartial }
        val tail = laps.firstOrNull { it.isPartial }
        val total = laps.sumOf { it.distanceM }
        val head = if (full > 0) full.toString() + " 圈 × " + Math.round(laneM) + " 米" else ""
        val tailText = if (tail != null) " + " + tail.label else ""
        return (head + tailText).trim() + "（共 " + Math.round(total) + " 米）"
    }
}
