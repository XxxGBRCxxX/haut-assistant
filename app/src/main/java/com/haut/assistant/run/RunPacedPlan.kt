package com.haut.assistant.run

/**
 * 边跑边传的**排期表**：把「一次性上传」拆成「跑到第 N 秒该交哪一批」。
 *
 * 真实 App 是边跑边传的：轨迹点每 ~15 秒交一批、步数每段结束交一段、配速每 50 米交一段。
 * 我们目前是生成完一口气全交（服务端也认，但「一口气 350 个点」和真机行为差得远）。
 *
 * 这个对象只做纯计算，不发请求 —— 这样能在单测里验证排期对不对，
 * 真正发请求的地方（[SdApi.pushRun]）之后改成按排期循环即可。
 *
 * ## 时间轴口径
 * 全部用**相对开跑的时刻（秒）**，与 `samples[i].tMs - samples[0].tMs` 一致。
 */
object RunPacedPlan {

    /** 一批轨迹点：`atSec` 秒时该把这批交上去。 */
    data class PoiBatch(val atSec: Int, val points: List<RunTrack.Sample>)

    /**
     * 把轨迹点按 [poiIntervalS] 秒切批。
     *
     * @param poiIntervalS 服务端 `poiInterval`（默认 15 秒）
     * @param maxPerBatch 单批上限（服务端一批别超过 100 个）
     */
    fun poiBatches(
        samples: List<RunTrack.Sample>,
        poiIntervalS: Int = 15,
        maxPerBatch: Int = 100
    ): List<PoiBatch> {
        if (samples.isEmpty()) return emptyList()
        val t0 = samples.first().tMs
        val step = poiIntervalS.coerceAtLeast(5) * 1000L
        val out = ArrayList<PoiBatch>()
        var current = ArrayList<RunTrack.Sample>()
        var bucketEnd = t0 + step
        for (s in samples) {
            if (s.tMs > bucketEnd && current.isNotEmpty()) {
                // 一个时间桶可能超过 maxPerBatch，继续按数量切
                current.chunked(maxPerBatch).forEach { c ->
                    out.add(PoiBatch(atSec = ((c.last().tMs - t0) / 1000).toInt(), points = c))
                }
                current = ArrayList()
                while (bucketEnd < s.tMs) bucketEnd += step
            }
            current.add(s)
        }
        if (current.isNotEmpty()) {
            current.chunked(maxPerBatch).forEach { c ->
                out.add(PoiBatch(atSec = ((c.last().tMs - t0) / 1000).toInt(), points = c))
            }
        }
        return out
    }

    /**
     * 步数分段按「每段结束时刻」排期（第 i 段在 `(i+1)*stepInterval` 秒交）。
     *
     * @return 每个元素是「该在第几秒交、交前几段」
     */
    fun stepSchedule(segmentCount: Int, stepIntervalS: Int = 20): List<Pair<Int, Int>> {
        if (segmentCount <= 0) return emptyList()
        val interval = stepIntervalS.coerceAtLeast(5)
        return (1..segmentCount).map { i -> i * interval to i }
    }

    /**
     * 配速分段按「每段结束时刻」排期（第 i 段在 `(i+1)*paceInterval` 米对应的时间交）。
     *
     * 这里用**距离**排期，时间由轨迹推出来：调用方给出每段结束的秒数即可。
     */
    fun paceSchedule(segmentEndSec: List<Int>): List<Pair<Int, Int>> =
        segmentEndSec.mapIndexed { i, sec -> sec to i + 1 }

    /**
     * 把排期压缩成「到第 N 秒，一共该交了多少批」—— 供回放循环里用：
     * 每推进一个采样点就查一次，比逐条 `if` 好读。
     */
    fun dueCount(ends: List<Int>, elapsedSec: Int): Int =
        ends.count { it <= elapsedSec }
}
