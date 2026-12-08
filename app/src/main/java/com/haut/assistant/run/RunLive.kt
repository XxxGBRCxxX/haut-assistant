package com.haut.assistant.run

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * 实时生成跑步轨迹：摇杆与手绘两种。
 *
 * ## 与 [RunTrack] 的区别
 *
 * [RunTrack] 是「给一个形状，一次性算完整条轨迹」——适合自动模式（绕圈、跑道）。
 * 这里是「用户一边操作，轨迹一边长出来」——适合摇杆与手绘。
 *
 * ## 两种模式的规则（用户定的，不是我自己想的）
 *
 * ### 摇杆
 *
 * - **拖动时**按当前设置的配速前进，方向由摇杆偏移决定
 * - **松手就停**，轨迹不再增长（不是「惯性滑行」，也不是「继续按上次方向跑」）
 * - 每 [intervalSec] 秒采一个点，坐标带**随机抖动**（模拟 GPS 误差）
 *
 * ### 手绘
 *
 * - 用户手指在屏幕上画，**每 1 秒记一个点**
 * - 画得再快也只按秒采，这样轨迹点密度稳定
 * - 停止画了就不长点
 *
 * ## 为什么把抖动放这一层
 *
 * [RunTrack.simulate] 里也有抖动，那是给自动模式的。这里因为点是一个个长出来的，
 * 得在生成那一刻就把抖动加上，否则事后加会破坏「点间距 = 配速 × 时间」的关系。
 */
object RunLive {

    /** 一秒一个点。用户明确要求的口径。 */
    const val INTERVAL_SEC = 1.0

    /** 纬度方向 1 度约多少米（够用的近似）。 */
    private const val M_PER_LAT = 111320.0

    /**
     * 摇杆状态。
     *
     * @param lat / [lng] 当前位置
     * @param points 已经长出来的轨迹点
     * @param totalM 累计距离（米）
     * @param elapsedSec 累计时长（秒）
     */
    data class JoystickState(
        val lat: Double,
        val lng: Double,
        val points: List<RunTrack.LatLng> = emptyList(),
        val totalM: Double = 0.0,
        val elapsedSec: Double = 0.0,
        val stopped: Boolean = true
    ) {
        /** 平均配速（秒/公里）。距离太短时算不出来，回 null **不编**。 */
        val avgPaceSecPerKm: Double?
            get() = if (totalM < 5.0) null else elapsedSec / (totalM / 1000.0)
    }

    /**
     * 摇杆走一步。
     *
     * @param st 当前状态
     * @param dirX 摇杆横向偏移，-1..1（右为正）
     * @param dirY 摇杆纵向偏移，-1..1（**上为正**，跟用户直觉一致）
     * @param paceSecPerKm 当前设置的配速（秒/公里）
     * @param dtSec 这一步过了多少秒（通常就是 [INTERVAL_SEC]）
     * @param jitterM 坐标抖动幅度（米），模拟 GPS 误差
     * @param rnd 随机源（单测可注入固定种子）
     *
     * **摇杆在正中间（dirX=dirY=0）时算「松手」**：不长点、不走路、`stopped=true`。
     */
    fun joystickStep(
        st: JoystickState,
        dirX: Double,
        dirY: Double,
        paceSecPerKm: Int,
        dtSec: Double = INTERVAL_SEC,
        jitterM: Double = 0.6,
        rnd: Random = Random.Default
    ): JoystickState {
        val mag = kotlin.math.sqrt(dirX * dirX + dirY * dirY)
        // 摇杆回中 = 松手 = 停。**不是减速走**，是真停。
        if (mag < 0.02) {
            return st.copy(stopped = true)
        }

        val step = dtSec.coerceAtLeast(0.0)
        if (step <= 0.0) return st

        // 这一步走多远：速度 = 1000 米 / 配速秒
        val speed = 1000.0 / paceSecPerKm.coerceAtLeast(60).toDouble()
        val dist = speed * step

        // 方向归一化（摇杆推到底也只有 1 倍速，不因为斜推就更快）
        val nx = dirX / mag
        val ny = dirY / mag

        // 换算成经纬度增量。ny 是「向上为正」，纬度也是「向北为正」，方向一致
        val dLat = (ny * dist) / M_PER_LAT
        val dLng = (nx * dist) / (M_PER_LAT * cos(Math.toRadians(st.lat)).coerceAtLeast(1e-6))

        // 叠加抖动（米级，换回经纬度）
        val jLat = if (jitterM > 0) (rnd.nextDouble(-jitterM, jitterM)) / M_PER_LAT else 0.0
        val jLng = if (jitterM > 0) {
            rnd.nextDouble(-jitterM, jitterM) / (M_PER_LAT * cos(Math.toRadians(st.lat)).coerceAtLeast(1e-6))
        } else 0.0

        val nLat = st.lat + dLat + jLat
        val nLng = st.lng + dLng + jLng
        val p = RunTrack.LatLng(nLat, nLng)

        return st.copy(
            lat = nLat,
            lng = nLng,
            points = st.points + p,
            totalM = st.totalM + dist,
            elapsedSec = st.elapsedSec + step,
            stopped = false
        )
    }

    /**
     * 手绘：把屏幕上的触点序列变成轨迹。
     *
     * 规则是**每 1 秒记一个点**——不管用户一秒里划了多少像素，
     * 只按时间采，这样轨迹点的密度是稳定的（上报时更像个真在跑的人）。
     *
     * @param samples 触点：`(屏幕相对坐标 x, y, 时刻毫秒)`，
     *                x/y 是 0..1 的归一化值（左下原点由调用方决定，这里只按比例换经纬度）
     * @param originLat / [originLng] 画布左上角对应的经纬度
     * @param spanM 画布整幅对应的实际距离（米）。用它把 0..1 的坐标换算成米
     *
     * @return 轨迹点（按时间顺序）。**不足两个点回空表**——一个点画不成线。
     */
    fun drawPath(
        samples: List<Triple<Float, Float, Long>>,
        originLat: Double,
        originLng: Double,
        spanM: Double
    ): List<RunTrack.LatLng> {
        if (samples.size < 2) return emptyList()

        val picked = ArrayList<RunTrack.LatLng>()

        // 按时间排序（用户可能画着画着抬手指，触点顺序不保证单调）
        val sorted = samples.sortedBy { it.third }
        var lastMs = Long.MIN_VALUE
        for ((x, y, t) in sorted) {
            // 第一点必记；之后每满 1000 毫秒记一个
            if (lastMs == Long.MIN_VALUE || t - lastMs >= 1000L) {
                picked.add(toLatLng(x, y, originLat, originLng, spanM))
                lastMs = t
            }
        }
        // 末点补一个：用户抬手那一刻的位置，比「整秒采样」更贴近他实际画的终点
        val last = sorted.last()
        val tail = toLatLng(last.first, last.second, originLat, originLng, spanM)
        if (picked.isEmpty() || picked.last() != tail) picked.add(tail)

        if (picked.size < 2) return emptyList()

        // 补成封闭图形 —— 手绘抬手时往往离起点还有一截，
        // 不闭合提交上去会被机审当成「路线不完整」。
        return RunFence.closePolygon(picked)
    }

    /** 归一化坐标 → 经纬度。y 向下为正（屏幕坐标），所以纬度要减。 */
    private fun toLatLng(
        x: Float,
        y: Float,
        originLat: Double,
        originLng: Double,
        spanM: Double
    ): RunTrack.LatLng {
        val cx = x.coerceIn(0f, 1f).toDouble()
        val cy = y.coerceIn(0f, 1f).toDouble()
        val north = (0.5 - cy) * spanM        // 屏幕上边 = 北
        val east = (cx - 0.5) * spanM
        val lat = originLat + north / M_PER_LAT
        val lng = originLng + east / (M_PER_LAT * cos(Math.toRadians(originLat)).coerceAtLeast(1e-6))
        return RunTrack.LatLng(lat, lng)
    }

    /**
     * 把任意一串点算成 [RunTrack.Result]，这样摇杆和手绘的结果也能走现成的上报流程。
     *
     * @param paceSecPerKm 配速；步频步幅按它推
     * @param cadence 步频（步/分）
     * @param strideM 步幅（米）。<=0 时按「距离 / 步数」反推
     */
    fun toResult(
        points: List<RunTrack.LatLng>,
        paceSecPerKm: Int,
        cadence: Int,
        strideM: Double = 0.0
    ): RunTrack.Result? {
        if (points.size < 2) return null

        var dist = 0.0
        for (i in 1 until points.size) dist += RunTrack.haversine(points[i - 1], points[i])
        if (dist < 1.0) return null

        // 时长由距离和配速推：配速是「每公里多少秒」
        val duration = (dist / 1000.0 * paceSecPerKm).toInt().coerceAtLeast(1)
        // 步数：有步幅就按步幅算，没有就按步频 × 时长
        val steps = if (strideM > 0.01) {
            (dist / strideM).toInt().coerceAtLeast(1)
        } else {
            (duration / 60.0 * cadence).toInt().coerceAtLeast(1)
        }
        val actualStride = dist / steps

        // 采样点：时间按配速均分
        val samples = points.mapIndexed { i, p ->
            val t = if (points.size <= 1) 0L else (duration.toLong() * 1000L * i / (points.size - 1))
            RunTrack.Sample(p.lat, p.lng, t, 5.0)
        }

        // 分段：每 SEGMENT_M 米一段
        val segCount = kotlin.math.max(1, (dist / RunTrack.SEGMENT_M).toInt())
        val paceSeg = MutableList(segCount) { paceSecPerKm }
        val stepSeg = MutableList(segCount) { kotlin.math.max(1, (RunTrack.SEGMENT_M / actualStride).toInt()) }
        val strideSeg = MutableList(segCount) { kotlin.math.round(actualStride * 100).toInt() }

        return RunTrack.Result(
            samples = samples,
            distanceM = dist,
            durationS = duration,
            stepCount = steps,
            strideM = actualStride,
            paceSegments = paceSeg,
            stepSegments = stepSeg,
            strideSegments = strideSeg
        )
    }

    /** 轨迹的自查：明显不合理的地方列出来（给用户看，不偷偷改）。 */
    fun audit(points: List<RunTrack.LatLng>, paceSecPerKm: Int): List<String> {
        val out = ArrayList<String>()
        if (points.size < 2) {
            out.add("轨迹点不足两个，画不成线")
            return out
        }
        var maxGap = 0.0
        var total = 0.0
        for (i in 1 until points.size) {
            val d = RunTrack.haversine(points[i - 1], points[i])
            if (d > maxGap) maxGap = d
            total += d
        }
        // 每秒最多能走多远（配速决定）
        val maxPerSec = 1000.0 / paceSecPerKm.coerceAtLeast(60).toDouble()
        if (maxGap > maxPerSec * 3) {
            out.add("有一段的间距是 " + "%.1f".format(maxGap) + " 米，按这个配速一秒最多走 " +
                "%.1f".format(maxPerSec) + " 米 —— 差了三倍以上，提交时可能被当成跳点")
        }
        if (abs(total) < 1.0) out.add("总距离不到 1 米，提交上去等于没跑")
        return out
    }
}
