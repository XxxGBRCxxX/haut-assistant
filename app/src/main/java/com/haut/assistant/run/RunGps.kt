package com.haut.assistant.run

/**
 * GPS 质量序列（**纯逻辑**，可单测）。
 *
 * ## 为什么要它（2026-10-29，B站「闪动校园封禁机制」那条视频的实证）
 * 评论区里两条经验与我们的抓包对得上：
 * 1. 「**易盾**」——闪动用网易易盾做设备风险画像，2999 是它给的结论；
 * 2. 「**封号大部分是因为 GPS 信号没有或者不稳定**」——信号质量本身就是判据。
 *
 * 我们以前给每个点都写 `satellites: 18`、`accuracy: 2.4/2.7/3.0` —— **一路恒定**。
 * 真手机不是这样：开阔处 12–25 颗，进教学楼/树荫/桥洞会掉到 4–8 颗，
 * 精度随之从 2.5 米抖到 12 米。恒定值恰恰是「模拟器」的指纹。
 *
 * 这里给出一条**确定性**的质量序列（同一份轨迹、同一个种子 → 结果固定，便于复现与对账）：
 * - 基线卫星数 12–22 颗、基线精度 2.5–5.5 米；
 * - 每 60 秒里随机挑 8–16 秒做「弱信号段」：卫星 4–8 颗、精度 8–14 米；
 * - 起跑前 20 秒与结束前 15 秒各给一小段「刚定位上/收尾」的抖动。
 */
object RunGps {

    /** 一颗卫星/一次精度的读数。 */
    data class Reading(val satellites: Int, val accuracy: Double, val weak: Boolean)

    /** 每分钟平均出现几段弱信号（决定「像不像」）。 */
    private fun hash(x: Long): Long {
        var v = x * -0x61c8864680b583ebL
        v = v xor (v ushr 33)
        v *= -0xae502812aa7333L
        v = v xor (v ushr 29)
        return v
    }

    /** [0, n) 之间的确定性伪随机。 */
    private fun pick(seed: Long, i: Int, n: Int): Int =
        ((hash(seed * 31 + i) ushr 33) % n.toLong()).toInt().let { if (it < 0) it + n else it }

    /**
     * 第 [i] 个采样点的质量。
     *
     * @param i 采样点序号（0 开始）
     * @param sampleSec 采样间隔（秒），用来把「秒」换算成「点」
     * @param seed 种子（同一份轨迹给同一个，结果可复现）
     */
    fun at(i: Int, sampleSec: Int = 2, seed: Long = 0L): Reading {
        val perSec = sampleSec.coerceAtLeast(1)
        val perMin = 60 / perSec
        val minuteIdx = i / perMin
        val inMinute = i % perMin

        // 本分钟里挑一段弱信号（8–16 秒），位置按种子决定
        val weakLen = (8 / perSec).coerceAtLeast(2) + pick(seed, minuteIdx * 7, 5)
        val weakStart = pick(seed, minuteIdx * 13 + 1, Math.max(1, perMin - weakLen))
        val weak = inMinute in weakStart until (weakStart + weakLen)

        // 起跑前 20 秒 / 结束前 15 秒也偏弱（刚搜到星、收尾抬手看表）
        val warm = i < (20 / perSec)
        val tail = false // 结尾由调用方按总点数判，这里不猜

        return if (weak || warm) {
            Reading(
                satellites = 4 + pick(seed, i * 3 + 2, 5),          // 4–8 颗（树荫/桥洞）
                accuracy = 7.0 + pick(seed, i * 5 + 3, 61) / 10.0,  // 7.0–13.0 米
                weak = true
            )
        } else {
            // **基线往上调过**（2026-11-20）：拿官方那条真记录（`26110607142714569`）
            // 逐字段比对，它的 `satellites` 是 **19..74**、`accuracy` 是 **3..6**，
            // 而我们原来给的是 12–22 颗、2.5–5.5 米 —— 卫星数整体低了七八颗。
            // 真实手机在城市空旷处通常能看到 20 颗以上，12 颗属于「刚进操场还没搜全」。
            //
            // 上限取 34 而不是 74：GPS 星座可见卫星本来就在 30 颗上下，
            // 74 那条更像是把多星座（GPS+北斗+GLONASS+伽利略）全算进去了，
            // 各厂商口径不一，取一个**保守且不显眼**的上界更稳。
            Reading(
                satellites = 19 + pick(seed, i * 11 + 4, 16),        // 19–34 颗
                accuracy = 3.0 + pick(seed, i * 17 + 5, 31) / 10.0,  // 3.0–6.0 米
                weak = tail
            )
        }
    }

    /** 丢点（真实手机偶尔会漏一个点）：约 1.5% 的点没有有效读数。 */
    fun dropped(i: Int, seed: Long = 0L): Boolean = pick(seed + 991, i, 67) == 0
}
