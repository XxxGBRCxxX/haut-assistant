package com.haut.assistant.run

/**
 * 入场 / 出场那两截「斜线」（**纯逻辑**，可单测）。
 *
 * ## 为什么要它（2026-10-29 用户给的官方截图）
 * 官方 App 的记录详情里，轨迹**不是从跑道正中开始的**：
 * - 10/16 06:40 那条（2.028 km）：左下有一条明显从场外斜插进跑道的线，末尾还甩出去一截；
 * - 10/21 17:30 那条（2.002 km）：同样有一条从跑道外侧拐进来的斜线。
 *
 * 而我们的轨迹是从跑道起点直接开跑、跑完就停在圈上 —— 圈圆得过分、进出都太干净。
 * 真人是「从宿舍/看台走过来 → 踏上跑道 → 跑几圈 → 减速走出去」。
 *
 * ## 做法
 * - **入场**：从路径起点沿「来时的切线反方向」退 [entryM] 米（默认 28 米，随机 25–45），
 *   插 3–6 个带微小弧度的中间点，接回起点；
 * - **出场**：从路径终点沿切线再走 [exitM] 米（默认 12 米，随机 8–20），插 2–4 个点；
 * - 给了围栏就**逐点校验**，一旦出界就把那段缩短（最多缩到 1/3），绝不把点甩到围栏外
 *   —— 服务端对「围栏外的点」是要判无效的。
 *
 * 全部按米算、按经纬度落地；随机用确定性 LCG（同一份轨迹可复现）。
 */
object RunEntry {

    /** 入场默认距离（米）与区间。 */
    const val ENTRY_MIN_M = 25.0
    const val ENTRY_MAX_M = 45.0

    /** 出场默认距离（米）与区间。 */
    const val EXIT_MIN_M = 8.0
    const val EXIT_MAX_M = 20.0

    private fun rand(seed: Long, salt: Int): Double {
        var v = (seed * 6364136223846793005L + salt * 1442695040888963407L)
        v = v xor (v ushr 33)
        v *= -0xae502812aa7333L
        v = v xor (v ushr 29)
        val m = (v ushr 11).toDouble() / (1L shl 53).toDouble()
        return if (m < 0) -m else m
    }

    /** 沿 [from]→[to] 的方向，把点平移 [meters] 米。 */
    private fun move(from: RunTrack.LatLng, to: RunTrack.LatLng, meters: Double): RunTrack.LatLng {
        val dLat = to.lat - from.lat
        val dLng = to.lng - from.lng
        val len = Math.hypot(dLat, dLng)
        if (len < 1e-12) return from
        val cosLat = Math.cos(Math.toRadians(from.lat)).coerceAtLeast(0.2)
        return RunTrack.LatLng(
            from.lat + (dLat / len) * (meters / 111320.0),
            from.lng + (dLng / len) * (meters / (111320.0 * cosLat))
        )
    }

    /**
     * 给一条闭合路径加上入场与出场。
     *
     * @param path 闭合路径（首尾相接的一圈或多圈）
     * @param fence 围栏（可空）；给了就保证新加的点都在围栏内
     * @param entryM 入场长度（米）；<=0 用默认随机值
     * @param exitM 出场长度（米）；<=0 用默认随机值
     * @param seed 随机种子
     */
    fun decorate(
        path: List<RunTrack.LatLng>,
        fence: List<RunTrack.LatLng> = emptyList(),
        entryM: Double = 0.0,
        exitM: Double = 0.0,
        seed: Long = 0L
    ): List<RunTrack.LatLng> {
        if (path.size < 3) return path

        val start = path.first()
        val afterStart = path[1]
        val end = path.last()
        val beforeEnd = path[path.size - 2]

        val entry = if (entryM > 0) entryM else ENTRY_MIN_M + (ENTRY_MAX_M - ENTRY_MIN_M) * rand(seed, 1)
        val exit = if (exitM > 0) exitM else EXIT_MIN_M + (EXIT_MAX_M - EXIT_MIN_M) * rand(seed, 2)

        val out = ArrayList<RunTrack.LatLng>(path.size + 10)

        // ① 入场：从场外斜插回起点
        val entryPts = ArrayList<RunTrack.LatLng>()
        var len = entry
        while (len > entry / 3.0) {
            val far = move(start, afterStart, -len)   // 沿「来时的反方向」退 len 米
            // 略微带点弧度：往里侧偏一点点，别是一条几何直线
            val arc = (len / entry) * 1.6 * (rand(seed, 11).let { if (it > 0.5) 1 else -1 })
            val first = RunTrack.LatLng(far.lat + arc / 111320.0, far.lng)
            val ok = fence.size < 3 ||
                (RunFence.pointInPolygonTol(first.lat, first.lng, fence, tolM = 2.0) &&
                    RunFence.pointInPolygonTol(far.lat, far.lng, fence, tolM = 2.0))
            if (ok) {
                entryPts.add(far)
                break
            }
            len *= 0.66
        }
        // 倒退着生成，所以这里反过来接：最远的点在最前
        entryPts.reverse()
        if (entryPts.isNotEmpty()) {
            val far = entryPts.first()
            val n = 3 + (rand(seed, 3) * 3).toInt().coerceIn(0, 3)   // 3–6 段
            for (k in 1 until n) {
                val t = k.toDouble() / n
                out.add(
                    RunTrack.LatLng(
                        far.lat + (start.lat - far.lat) * t,
                        far.lng + (start.lng - far.lng) * t
                    )
                )
            }
        }

        // ② 原路径
        out.addAll(path)

        // ③ 出场：跑完再往外走几步
        var len2 = exit
        while (len2 > exit / 3.0) {
            val far = move(beforeEnd, end, len2)
            val ok = fence.size < 3 || RunFence.pointInPolygonTol(far.lat, far.lng, fence, tolM = 2.0)
            if (ok) {
                val n = 2 + (rand(seed, 4) * 3).toInt().coerceIn(0, 2)   // 2–4 段
                for (k in 1..n) {
                    val t = k.toDouble() / n
                    out.add(
                        RunTrack.LatLng(
                            end.lat + (far.lat - end.lat) * t,
                            end.lng + (far.lng - end.lng) * t
                        )
                    )
                }
                break
            }
            len2 *= 0.66
        }
        return out
    }
}
