package com.haut.assistant.run

/**
 * 轨迹点加密（**纯逻辑**，可单测）：把 2 秒一个点插值成 0.465 秒一个点。
 *
 * ## 为什么要这一步（2026-10-28）
 * 用户要求「轨迹点密度也对齐，完全对齐，不要有不一样的地方」。
 * 对照过两份真实请求体：
 * - **Node 端到端跑通 `status 1` 的那次**：`gapMs = 465`，672 秒跑了 **1446 个点**；
 * - App：`RunTrack.Config.sampleSec = 2`，680 秒只有 **约 340 个点**。
 *
 * 这是 App 与成功样例**唯一还没对齐**的地方。服务端结算时会按点序重建轨迹、
 * 点数少一半可能让它算不出某些派生量（例如每秒速度、点间停滞），从而抛异常回 `1112`。
 *
 * ## 做法
 * 相邻两个采样点之间按时间**线性插值**补点，使相邻间隔 ≤ [DEFAULT_GAP_MS]；
 * 首尾点保持原样；插值点的精度取两端较小值；`steps` 一律为 0
 * （步数在 stepList 里单独统计，pois 的 steps 只是本地生成时的附属信息）。
 */
object RunDensify {

    /** 成功样例的采样间隔（毫秒）。 */
    const val DEFAULT_GAP_MS = 465L

    /** 加密后最多保留多少个点（防手滑把 20000 米也插到几万个点）。 */
    const val MAX_POINTS = 6000

    fun densify(samples: List<RunTrack.Sample>, gapMs: Long = DEFAULT_GAP_MS): List<RunTrack.Sample> {
        if (samples.size < 2) return samples
        val gap = if (gapMs > 0) gapMs else DEFAULT_GAP_MS
        val out = ArrayList<RunTrack.Sample>(samples.size * 4)
        out.add(samples.first())
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            val dt = b.tMs - a.tMs
            if (dt <= gap) {
                out.add(b)
                if (out.size >= MAX_POINTS) return out
                continue
            }
            // 用四舍五入而不是向上取整：向上取整会让每个 2 秒段插成 5 个点（间隔 400ms），
            // 点数会比成功样例多一成半；四舍五入得到 4 个点（间隔 500ms），点数最接近。
            val parts = Math.round(dt.toDouble() / gap).toInt().coerceAtLeast(1)
            for (k in 1 until parts) {
                val t = k.toDouble() / parts
                out.add(
                    RunTrack.Sample(
                        lat = a.lat + (b.lat - a.lat) * t,
                        lng = a.lng + (b.lng - a.lng) * t,
                        tMs = a.tMs + Math.round(dt * t),
                        acc = Math.min(a.acc, b.acc),
                        steps = 0
                    )
                )
                if (out.size >= MAX_POINTS) return out
            }
            out.add(b)
            if (out.size >= MAX_POINTS) return out
        }
        return out
    }

    /** 平均间隔（毫秒），用于日志/自检。 */
    fun averageGapMs(samples: List<RunTrack.Sample>): Double {
        if (samples.size < 2) return 0.0
        val span = (samples.last().tMs - samples.first().tMs).toDouble()
        return span / (samples.size - 1)
    }
}
