package com.haut.assistant.run

/**
 * 把「这一趟跑了多少步」切成服务端要的分段数组（**纯逻辑**，可单测）。
 *
 * ## 为什么需要它（2026-10-27 用户截图）
 * 记录详情页的「步频」曲线以前是一条直线：`simulate` 里明明有 AR(1) 的步频抖动，
 * 但提交时 `stepList` 是**按时间比例把总步数平均摊**到每一段的 —— 抖动在最后一步被抹平了。
 * 现在改成**用每个采样点自带的步数增量**去汇总，抖动就原样落到服务端（于是曲线有起伏）。
 *
 * ## 两条硬约束
 * 1. 各段 `step` 之和必须等于 `result.stepCount`（服务端会拿它和完赛的 `totalStep` 对）；
 * 2. 没有采样步数信息（全是 0，比如外部构造的 Result）时**退回均匀摊**，不交一张全 0 的表。
 */
object RunSteps {

    /** 默认分段长度（秒）。服务端 `stepInterval` 也是这个数。 */
    const val DEFAULT_SEGMENT_S = 60

    /**
     * 步数分段的两种算法（用户 2026-10-28：「步频抖动做成配置选项，可以修改」）。
     *
     * - [EVEN]：总步数按时间比例均匀摊（**Node 端到端跑通 `status 1` 的那次就是这个**，
     *   属于已验证形态；代价是记录详情里的步频曲线是一条直线）；
     * - [JITTER]：按每个采样点自带的步数增量汇总（曲线有起伏，观感更真实），
     *   但**这条形态没有在真机/真服务端验证过**，选它就要接受「可能被判步频异常」的风险。
     *
     * 默认 [EVEN]：先保证提交能过；想要曲线起伏的用户可以自己切。
     */
    enum class Mode { EVEN, JITTER, HUMAN }

    /** 按模式分派到具体算法（界面只管选模式，不再各写一份 if）。 */
    fun forMode(
        mode: Mode,
        samples: List<RunTrack.Sample>,
        stepCount: Int,
        durationS: Int,
        segSec: Int = DEFAULT_SEGMENT_S,
        /** HUMAN 形态的随机种子（同一份轨迹同一个种子 → 可复现）。 */
        seed: Long = 0L
    ): List<Map<String, Any?>> = when (mode) {
        Mode.JITTER -> segments(samples, stepCount, durationS, segSec)
        Mode.EVEN -> segmentsEven(stepCount, durationS, segSec)
        Mode.HUMAN -> segmentsHuman(stepCount, durationS, segSec, seed)
    }

    /**
     * 按**时间比例均匀摊**要不要分段（2026-10-28：Node 端到端跑通 `status 1` 的那次就是这么发的）。
     *
     * 与 [segments] 的区别只有「每段步数怎么算」：这里是 `总步数 × 段秒数 ÷ 总秒数`，
     * 最后一段补差，**保证总和恒等于总步数**。
     * 之所以留着这条路：用户明确要求「不要再猜，完整按成功的逻辑来」——
     * 服务端结算时会对 stepList 做一致性校验，均匀摊是与成功样例逐值同形的写法。
     */
    fun segmentsEven(
        stepCount: Int,
        durationS: Int,
        segSec: Int = DEFAULT_SEGMENT_S
    ): List<Map<String, Any?>> {
        val per = if (segSec > 0) segSec else DEFAULT_SEGMENT_S
        val dur = durationS.coerceAtLeast(1)
        val nSeg = Math.max(1, Math.ceil(dur / per.toDouble()).toInt())
        val out = ArrayList<Map<String, Any?>>(nSeg)
        var cum = 0
        for (s in 0 until nSeg) {
            val startT = s * per
            val endT = Math.min(dur, startT + per)
            val startStep = cum
            val step = if (s == nSeg - 1) stepCount - startStep
            else Math.round(stepCount * (endT - startT).toDouble() / dur).toInt()
            val safe = step.coerceAtLeast(0)
            cum = startStep + safe
            out.add(
                linkedMapOf(
                    "index" to s,
                    "startTime" to startT,
                    "endTime" to endT,
                    "time" to (endT - startT),
                    "startStep" to startStep,
                    "endStep" to cum,
                    "step" to safe
                )
            )
        }
        return out
    }

    /**
     * **像真跑出来的**分段（2026-10-29 加，用户要求「完全模拟正常数据」）。
     *
     * 与 [segmentsEven] 的差别只有「每段分多少步」：走 [RunHumanize.cadence] ——
     * 起步爬升 → 中段起伏 → **收尾明显衰减**（官方三条真实记录的详情页都是这个形状，
     * 见 `RunHumanize` 类头那张表）。总和仍然精确等于 [stepCount]。
     */
    fun segmentsHuman(
        stepCount: Int,
        durationS: Int,
        segSec: Int = DEFAULT_SEGMENT_S,
        seed: Long = 0L,
        /** 采样点：给了就按每段速度调整步频（配速-步频自洽）。 */
        samples: List<RunTrack.Sample> = emptyList()
    ): List<Map<String, Any?>> {
        val per = if (segSec > 0) segSec else DEFAULT_SEGMENT_S
        val dur = durationS.coerceAtLeast(1)
        val nSeg = Math.max(1, Math.ceil(dur / per.toDouble()).toInt())
        // 把每段的真实秒数传下去：最后一段常不足 60 秒，按段均分会让它的步频虚高
        val secs = IntArray(nSeg) { s -> Math.min(dur, (s + 1) * per) - s * per }
        // 每段的速度（米/秒）：让「跑得快的那段步频也高」，与配速自洽
        val speeds = if (samples.size >= 2) segmentSpeeds(samples, secs, per) else null
        val steps = RunHumanize.cadence(secs, stepCount, seed, speeds)
        val out = ArrayList<Map<String, Any?>>(nSeg)
        var cum = 0
        for (s in 0 until nSeg) {
            val startT = s * per
            val endT = Math.min(dur, startT + per)
            val startStep = cum
            cum += steps[s]
            out.add(
                linkedMapOf(
                    "index" to s,
                    "startTime" to startT,
                    "endTime" to endT,
                    "time" to (endT - startT),
                    "startStep" to startStep,
                    "endStep" to cum,
                    "step" to steps[s]
                )
            )
        }
        return out
    }


    /** 每一段的平均速度（米/秒）：按采样点之间的球面距离累加。 */
    private fun segmentSpeeds(
        samples: List<RunTrack.Sample>,
        secs: IntArray,
        per: Int
    ): DoubleArray {
        val t0 = samples.first().tMs
        val dist = DoubleArray(secs.size)
        for (k in 1 until samples.size) {
            val sec = ((samples[k].tMs - t0) / 1000).toInt()
            val seg = (sec / per).coerceIn(0, secs.size - 1)
            dist[seg] += RunFence.haversine(samples[k - 1].lat, samples[k - 1].lng, samples[k].lat, samples[k].lng)
        }
        return DoubleArray(secs.size) { i ->
            val s = secs[i].coerceAtLeast(1).toDouble()
            dist[i] / s
        }
    }

    /**
     * 生成 `uploadSteps` / `finishFreeRun` 要的 stepList。
     *
     * 每段字段：`index / startTime / endTime / time / startStep / endStep / step`
     * （与真实抓包一致；`time` 是该段秒数）。
     */
    fun segments(
        samples: List<RunTrack.Sample>,
        stepCount: Int,
        durationS: Int,
        segSec: Int = DEFAULT_SEGMENT_S
    ): List<Map<String, Any?>> {
        val per = if (segSec > 0) segSec else DEFAULT_SEGMENT_S
        val dur = durationS.coerceAtLeast(1)
        val nSeg = Math.max(1, Math.ceil(dur / per.toDouble()).toInt())

        // 采样点自带的步数增量：为 0 时说明 Result 不是 simulate 造的
        val hasSteps = samples.any { it.steps > 0 }
        val perSeg = IntArray(nSeg)
        if (hasSteps && samples.size >= 2) {
            val base = samples.first().tMs
            var carry = 0.0
            for (i in 1 until samples.size) {
                val t = ((samples[i].tMs - base) / 1000.0)
                val idx = ((t - 1e-9) / per).toInt().coerceIn(0, nSeg - 1)
                // 把「这一拍的步数」记到它结束的那一段；最后一拍可能跨段，按时间比例摊
                val secsInSeg = Math.min(per.toDouble(), Math.max(0.0, (idx + 1) * per - t))
                val stepNow = samples[i].steps.toDouble()
                val inThis = if (stepNow <= 0.0) 0.0 else Math.min(stepNow, stepNow * secsInSeg / per)
                carry += inThis
                val whole = Math.floor(carry).toInt()
                if (whole > 0) {
                    perSeg[idx] += whole
                    carry -= whole
                }
            }
        } else {
            // 兜底：均匀摊（老行为），最后一段补差
            var cum = 0
            for (s in 0 until nSeg) {
                val startT = s * per
                val endT = Math.min(dur, startT + per)
                val step = if (s == nSeg - 1) stepCount - cum
                else Math.round(stepCount * (endT - startT).toDouble() / dur).toInt()
                perSeg[s] = step.coerceAtLeast(0)
                cum += perSeg[s]
            }
        }

        // 校正总和：多退少补到「段数最长的几段」，保证 == stepCount
        var total = perSeg.sum()
        if (total != stepCount) {
            val diff = stepCount - total
            if (diff > 0) {
                // 补到中段（跑得最稳的地方），比补到最后一段更自然
                perSeg[(nSeg / 2).coerceIn(0, nSeg - 1)] += diff
            } else {
                var need = -diff
                for (i in perSeg.indices.reversed()) {
                    if (need <= 0) break
                    val take = Math.min(need, perSeg[i])
                    perSeg[i] -= take
                    need -= take
                }
            }
            total = perSeg.sum()
        }

        val out = ArrayList<Map<String, Any?>>(nSeg)
        var cum = 0
        for (s in 0 until nSeg) {
            val startT = s * per
            val endT = Math.min(dur, startT + per)
            val startStep = cum
            val step = perSeg[s]
            cum += step
            out.add(
                linkedMapOf(
                    "index" to s,
                    "startTime" to startT,
                    "endTime" to endT,
                    "time" to (endT - startT),
                    "startStep" to startStep,
                    "endStep" to cum,
                    "step" to step
                )
            )
        }
        return out
    }
}
