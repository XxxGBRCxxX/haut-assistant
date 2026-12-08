package com.haut.assistant.run

/**
 * 「像真跑出来的」步频形态（**纯逻辑**，可单测）。
 *
 * ## 为什么需要它（2026-10-29 用户要求「完全模拟正常数据、支持随机偏差」）
 * 从官方 App 的三条真实记录里能读出同一件事：**步频不是一条平线**。
 *
 * | 记录 | 里程 | 用时 | 平均配速 | 总步数 | 平均步频 | 曲线形状 |
 * |---|---|---|---|---|---|---|
 * | 10/24 18:27 | 2.005 km | 11:12 | 5'35" | **1631** | **146** | 中段 130–168 起伏，**末段掉到 84** |
 * | 10/21 17:30 | 2.002 km | 11:12 | 5'36" | **1917** | **171** | 前 9 分钟 ~175 很稳，**末段掉到 90** |
 * | 10/16 06:40 | 2.028 km | 11:25 | 5'38" | **1900** | **166** | 中段 138–184 起伏，**末段掉到 60** |
 *
 * 共同点三条：① 起步 1–2 分钟略低于稳态（刚开始跑）；② 中段有 ±10% 的起伏；
 * ③ **最后 1 分钟左右明显掉速**（走到终点、抬手看表）。均匀摊出来的平线在详情页一眼就假。
 *
 * ## 约束
 * 每段步数之和**必须精确等于** `totalStep`（服务端会拿它和完赛的 `totalStep` 对账），
 * 所以这里先算权重、再按比例分配、最后把余数补到中段。
 */
object RunHumanize {

    /** 起步爬升占整段时间的比例（官方记录里大约前 1–2 分钟）。 */
    const val WARMUP_FRAC = 0.12

    /** 收尾衰减占整段时间的比例（官方记录里最后约 1 分钟）。 */
    const val TAIL_FRAC = 0.10

    /** 收尾时降到稳态的多少（官方 146→84 约 0.58，171→90 约 0.53，取 0.60 偏保守）。 */
    const val TAIL_RATIO = 0.60

    /** 起步时从稳态的多少开始（146/171 的曲线开头都比中段低一点，取 0.80）。 */
    const val WARMUP_RATIO = 0.80

    /** 中段起伏幅度（相对值）；官方曲线相邻段差约 5–12%。 */
    const val MID_JITTER = 0.07

    /**
     * 生成每段步数（长度 = 段数，**总和精确等于 [totalStep]**）。
     *
     * @param nSeg 段数（时长 ÷ 段长，向上取整）
     * @param totalStep 总步数（完赛要报的那个数）
     * @param seed 随机种子（同一份轨迹用同一个种子 → 可复现）
     */
    fun cadence(nSeg: Int, totalStep: Int, seed: Long = 0L): IntArray =
        cadence(IntArray(nSeg.coerceAtLeast(1)) { RunSteps.DEFAULT_SEGMENT_S }, totalStep, seed)

    /**
     * 按**每段的真实秒数**分配步数（这是必须的：最后一段常常不足 60 秒，
     * 按段均分会让那一段的「步/分钟」虚高好几倍，官方详情页一眼就看出假）。
     */
    fun cadence(
        segSecs: IntArray,
        totalStep: Int,
        seed: Long = 0L,
        /** 每段的平均速度（米/秒）；给了就按「快段步频高」再调一次权重（配速-步频自洽）。 */
        speeds: DoubleArray? = null
    ): IntArray {
        val seconds = if (segSecs.isEmpty()) intArrayOf(60) else segSecs
        val n = seconds.size
        val total = totalStep.coerceAtLeast(0)
        if (n == 1) return intArrayOf(total)
        if (total == 0) return IntArray(n)

        val warm = (n * WARMUP_FRAC).toInt().coerceAtLeast(1)
        val tail = Math.max(1, (n * TAIL_FRAC).toInt())
        // 三段不重叠：warm + tail 不能把整段吃掉
        val w = Math.min(warm, n - 2).coerceAtLeast(1)
        val t = Math.min(tail, n - w - 1).coerceAtLeast(1)
        val midStart = w
        val midEnd = n - t // 不含

        // ① 权重：起步爬升 → 中段起伏 → 收尾衰减
        val weight = DoubleArray(n) { 1.0 }
        for (i in 0 until w) {
            val k = (i + 1).toDouble() / w
            weight[i] = WARMUP_RATIO + (1.0 - WARMUP_RATIO) * k
        }
        var rnd = if (seed == 0L) 0x9E3779B9L else seed
        for (i in midStart until midEnd) {
            rnd = rnd * 6364136223846793005L + 1442695040888963407L
            val r = ((rnd ushr 33) % 2001L) / 1000.0 - 1.0   // [-1, 1]
            weight[i] = 1.0 + MID_JITTER * r
        }
        for (i in 0 until t) {
            val k = (i + 1).toDouble() / t                // 1/t … 1
            weight[n - t + i] = 1.0 - (1.0 - TAIL_RATIO) * k
        }

        // ② 按权重分配，余数补到中段（最稳的地方），保证总和精确
        // ② 权重 × 该段真实秒数：不足 60 秒的最后一段自然分到更少的步数
        for (i in 0 until n) weight[i] *= seconds[i].coerceAtLeast(1).toDouble()
        // ②b 配速-步频自洽（2026-10-29 评论区实证：「配速高步频低照样封」）：
        //     该段跑得越快，同样时间里的步数就该越多。指数取 0.35 —— 步幅也会随速度变，
        //     所以步频不该与速度线性同步（人跑快时主要是迈大步）。
        if (speeds != null && speeds.size == n) {
            val mean = speeds.filter { it > 0.0 }.average().let { if (it > 0.0) it else 1.0 }
            for (i in 0 until n) {
                val r = (speeds[i] / mean).coerceIn(0.6, 1.6)
                weight[i] *= Math.pow(r, 0.35)
            }
        }
        val sumW = weight.sum()
        val out = IntArray(n)
        var acc = 0
        for (i in 0 until n) {
            // 不 coerceAtLeast(1)：总步数比段数还少时，本来就必须有段是 0
            val v = Math.round(total * weight[i] / sumW).toInt().coerceAtLeast(0)
            out[i] = v
            acc += v
        }
        var diff = total - acc
        var cursor = if (midEnd > midStart) midStart else n - 1
        // 安全阀：正常几百轮内必然收敛；万一分配到了不可分的形态（比如要减的段全是 0），
        // 直接退出、把余数留在这里 —— 绝不允许死循环（2026-10-29 踩过：整份单测卡了十分钟）。
        var guard = 0
        val guardMax = n * 4 + 8
        while (diff != 0 && guard < guardMax) {
            guard++
            if (diff > 0) {
                out[cursor] += 1
                diff--
            } else if (out[cursor] > 0) {
                out[cursor] -= 1
                diff++
            }
            cursor = if (cursor + 1 >= n) 0 else cursor + 1
        }
        return out
    }

    /** 把每段步数摊成 stepList 的 `step` 字段，**其余字段由调用方按时间轴填**。 */
    fun cadenceOf(nSeg: Int, totalStep: Int, seed: Long = 0L): List<Int> =
        cadence(nSeg, totalStep, seed).toList()

    /** 一万次里检查用：把每段步数换算成「步/分钟」，给界面画曲线核对。 */
    fun perMinute(steps: IntArray, segSec: Int): List<Int> {
        val per = if (segSec > 0) segSec else 60
        return steps.map { Math.round(it * 60.0 / per).toInt() }
    }
}
