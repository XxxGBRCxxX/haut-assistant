package com.haut.assistant.run

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 自动校园跑的轨迹与数据生成。
 *
 * ## 形状
 * - [Shape.LANE]：两条直道 + 两个半圆（真操场），[lane] 生成；
 * - [Shape.RING]：正圆，最省事；
 * - [Shape.DRAW]：用户手绘的点连成线；
 * - [Shape.JOYSTICK]：摇杆实时走出来（不走这里）。
 *
 * 有真实围栏时优先用 [stadiumInFence]：在围栏里摆一条跑道，逐次缩小直到整圈都在界内。
 *
 * ## 数据
 * 采样循环照 EasyRun 的 `activity/generator` 同构：
 * 速度是 AR(1) 过程（起步慢、后段掉速、过弯减速），GPS 偏移是**相关噪声**
 * （ρ = exp(-dt/τ)），并带 6–28 秒的弱信号段；步频/步幅由同一时刻的速度推出，
 * 三者满足 `步幅 = 速度(m/min) ÷ 步频`，不会互相打架。
 *
 * 配速、步频、步幅都支持**区间**：区间是硬约束，波动只发生在区间内。
 *
 * ## 围栏约束
 * 每个采样点在加完噪声后都要过 [safeInside]（在界内且离边界 ≥1.5 米），
 * 不满足就把噪声缩回去、再不行朝质心收 —— 保证机审那条「不在有效跑步区域」不会踩。
 */
object RunTrack {

    /** 千卡系数（千卡/公里）。官方 2005 米 135 千卡、2049 米 138 千卡，反推就是 67.3。 */
    const val KCAL_PER_KM = 67.3

    /** 分段长度（米）。配速/步频/步幅都按这个粒度分段上报。 */
    const val SEGMENT_M = 200.0

    /** 暂停上限（秒）：服务端规则 `suspendTime = 120000` 毫秒，超过会被判静止异常。 */
    const val MAX_PAUSE_SEC = 120

    data class LatLng(val lat: Double, val lng: Double)

    /**
     * 学校操场的实际中心点（河南工业大学）。
     *
     * 坐标来源：服务端 `school/querySchoolFences` 下发的围栏中心（2026-10-26 实测），
     * 不是估算 —— 三个场地分别是：
     *  · 莲花街校区东操场 → 田径场2（113.548201）
     *  · 莲花街校区西操场 → 田径场1（113.546768）
     *  · 嵩山路校区操场   → 田径场（113.624753）
     */
    data class Court(val name: String, val lat: Double, val lng: Double, val fenceName: String)

    val CAMPUS_COURTS = listOf(
        Court("莲花街 · 东操场", 34.833644, 113.548201, "田径场2"),
        Court("莲花街 · 西操场", 34.833746, 113.546768, "田径场1"),
        Court("嵩山路 · 操场", 34.740308, 113.624753, "田径场")
    )

    data class Sample(
        val lat: Double,
        val lng: Double,
        val tMs: Long,
        val acc: Double,
        /** 这个采样点相对上一个点新增的步数（`simulate` 记的；外部构造的 Result 可以是 0）。 */
        val steps: Int = 0
    )

    /**
     * 生成参数。
     *
     * 配速单位是「秒/公里」（5'35" = 335）；步频「步/分」；步幅「米」。
     * [paceMinSec]/[paceMaxSec] 相等就是定速；步幅两值都给 0 表示由速度与步频自动推。
     *
     * ## 改这里的值之前先看 `docs/run-algo-params.json`（2026-11-20）
     * 那些默认值已经抄进了那份 JSON，Node 探针（`_work/sd_algo.js`）读的是它。
     * **改一处必须改两处**，否则 App 交上去和脚本交上去的记录会慢慢长得不像同一个人。
     * 逐项对应关系在 `docs/RUN-ALGO-SYNC.md` 的表格里。
     *
     * Kotlin 常量没法在运行时读 assets，所以这里是「手工同步」—— 这是唯一一处
     * 两边都得动手的地方，没法自动。
     */
    data class Config(
        val targetDistanceM: Double = 2005.0,
        val paceMinSec: Int = 335,
        val paceMaxSec: Int = 349,
        val cadenceMin: Int = 140,
        val cadenceMax: Int = 152,
        val strideMinM: Double = 1.18,
        val strideMaxM: Double = 1.28,
        /** 采样间隔（秒）。8.7.9 的 LocationComponent 是 3000ms，这里默认 2 秒。 */
        val sampleSec: Int = 2,
        /** GPS 抖动 σ（米）。 */
        val noiseSigma: Double = 1.6,
        /** 步频抖动幅度（步/分，AR(1) 的 σ）：0 = 完全平稳，1.8 = 默认，调大曲线更起伏。 */
        val cadenceJitter: Double = 1.8,
        /** 横向漂移幅度（米）。 */
        val wanderAmpM: Double = 3.2,
        /** GPS 噪声的时间相关常数（秒），真实手机约 28–32。 */
        val correlationSecs: Double = 30.0,
        /** 上报的定位精度基准（米）。 */
        val accuracyBase: Double = 3.5,
        /** 偏移限幅（米）。 */
        val maxOffsetM: Double = 2.6,
        /** 每公里配速抖动（秒/公里）：官方三条记录里每公里配速差 1–50 秒，默认 ±9 秒。 */
        val kmPaceJitterSec: Double = 9.0,
        /**
         * 自定义热量（千卡）。null = 按公式估。
         *
         * 公式 `体重 × 公里 × 1.036`，体重默认 65.5kg —— 拿用户那条真实记录反算的
         * （2.005 km / 136 kcal → 65.5 kg）。
         */
        val kcalOverride: Int? = null,

        /**
         * 自定义总时长（秒）。null = 由距离 ÷ 配速算。
         *
         * 填了它，配速会被反算成 `时长 / 公里数`；两者矛盾时**以时长为准**，
         * 因为「跑了 11 分钟」比「配速 5 分 34」更接近用户真正想表达的东西。
         */
        val durationSecOverride: Int? = null,
        /** 步幅抖动（相对值，0.06 = ±6 厘米量级）：影响 strideList 里每段的步幅。 */
        val strideJitterM: Double = 0.06,
        /** 是否加入场 / 出场那两截斜线（官方记录里都有）。 */
        val entryExit: Boolean = true,
        /** 入场长度（米）；0 = 按 25–45 米随机。 */
        val entryM: Double = 45.0,
        /** 出场长度（米）；0 = 按 8–20 米随机。 */
        val exitM: Double = 35.0,

        /**
         * 多圈横向错位（米）：每圈往外挪一点，让多圈的线**不完全重合**。
         *
         * 真实轨迹跑五圈几乎不会踩在同一条线上（人本来就会飘）；
         * 完全重合的同心线是最容易看出「假」的一种。0 = 完全重合。
         */
        val lapJitterM: Double = 1.2,

        /**
         * 偶发漂移的频率（每秒概率）。0 = 不要漂移。
         *
         * 真实 GPS 除了平滑噪声，还有**突发跳变**：走到树荫/楼边，位置一下偏 2–8 米、
         * 持续一两秒再回正。用户手绘图上那些小分叉就是它。
         *
         * 默认 0.12（平均 8 秒一次）。**别调大**：试过 2–5 米 / 持续 2–5 点，
         * 实际路径被拉长 30%，配速从 335 掉到 286 —— 服务端按 pois 重算距离，抖得越狠越虚。
         */
        val driftRatePerSec: Double = 0.12,

        /** 中途暂停：在跑到多少米处停一次（0 = 不停） */
        val pauseAtM: Double = 0.0,
        /** 暂停时长（秒）。**硬上限 120 秒** —— 服务端 paceAbnormalTime 就是 120，超了会被判异常。 */
        val pauseSec: Int = 0,
        /** 弱信号段触发概率（每秒）。 */
        val degradeRatePerSec: Double = 1.0 / 700.0,
        val seed: Long = 20261022L,  // 轨迹随机种子（入场/出场方向、毛刺都按它算，可复现）

        /**
         * **分圈单独参数**（2026-11-20）。空表 = 整段一套参数（以前的行为）。
         *
         * 每项只覆盖**设了的那几个字段**：`cadence = null` 表示这一段仍用
         * [cadenceMin]/[cadenceMax] 那套；给了就按给的值跑（仍带抖动，
         * 只是围绕这个新中心抖）。
         */
        val lapCfgs: List<LapCfg> = emptyList()
    )

    /**
     * **一段距离的单独参数**（2026-11-20 用户要求「每圈单独设」）。
     *
     * 只覆盖**设了的那几项**：`null` 表示「这一段仍按整体参数走」。
     * 所以「只给第 3 圈换个步频、别的都自动」是合法的。
     *
     * 起止距离由 [RunLapPlan] 算（它管「跑几圈」，这里管「那一圈怎么跑」）。
     */
    data class LapCfg(
        /** 这一段从多少米开始（含）。 */
        val fromM: Double,
        /** 到多少米结束（不含）。 */
        val toM: Double,
        /** 这一段的目标步频（步/分）；null = 用整体的。 */
        val cadence: Int? = null,
        /** 这一段的目标步幅（米）；null = 用整体的。 */
        val strideM: Double? = null,
        /** 这一段的热量（千卡）；目前只作展示，服务端按距离重算。 */
        val kcal: Int? = null
    ) {
        fun contains(d: Double): Boolean = d >= fromM && d < toM
    }

    /** 一次生成的结果。五套数据都在这里，界面与上报共用同一份。 */
    data class Result(
        val samples: List<Sample>,
        val distanceM: Double,
        val durationS: Int,
        val stepCount: Int,
        val strideM: Double,
        val paceSegments: List<Int>,
        val stepSegments: List<Int>,
        val strideSegments: List<Int>,
        /** 中途暂停次数（0 = 没停） */
        val pauseCount: Int = 0,
        /** 暂停累计毫秒（服务端 pauseTimes 的单位） */
        val pauseTimesMs: Long = 0L,
        /**
         * 用户自己填的热量（千卡）。null = 按距离估。
         *
         * 2026-11-19 加：服务端不校验热量与距离的关系（2.006km 填 136 它原样收下），
         * 所以允许直接指定。
         */
        val kcalOverride: Int? = null,

        /**
         * 这次跑步的随机种子。热量抖动按它派生 —— 同一次数据稳定，不同次不同。
         *
         * 为什么需要它：`kcal` 以前是纯算出来的（距离 × 67.3），**每次提交都是同一个数**。
         * 真人跑同样的距离，手表给的千卡每次都有几点出入（体重、气温、步频都在变），
         * 一成不变的整数反而是个明显的「机器痕迹」。
         */
        val seed: Long = 20261022L
    ) {
        val avgPaceSecPerKm: Int
            get() = if (distanceM <= 0) 0 else Math.round(durationS * 1000.0 / distanceM).toInt()

        /**
         * 千卡。服务端口径是**按距离线性**的：
         * 官方那条 2005 米 = 135 千卡、2049 米 = 138 千卡 ⇒ 约 67.3 千卡/公里。
         *
         * **带 ±4% 抖动**（2026-11-20）：由 [seed] 派生，同一份数据每次算出来一样，
         * 不同次不同。纯线性算出来每次都相同，反而像脚本。
         * 手填过 [kcalOverride] 就以手填为准，不抖。
         */
        val kcal: Int
            get() = kcalOverride ?: run {
                val base = distanceM / 1000.0 * KCAL_PER_KM
                val jitter = 1.0 + ((seed % 81L) - 40L) / 1000.0
                Math.round(base * jitter).toInt()
            }
    }

    // ────────────────────────── 机审阈值 ──────────────────────────
    /**
     * 学校那套机审阈值（服务端 `querySunRunAbstractInfoV2` 的 `schoolDemandRule`）。
     *
     * 默认是河南工大 2026-2027-1 那套：≥2000 米、配速 180–480、步幅 150cm、摆动 2。
     * 只用于**本地自检**（提交前提示「这次可能不合格」），服务端才是权威。
     *
     * 注意两个配速字段的命名是**反的**（沿用旧代码）：
     * `maxPaceSecPerKm` 是**数值最小**那个（180 = 最快），
     * `minPaceSecPerKm` 是**数值最大**那个（480 = 最慢）。
     */
    data class Limits(
        val minDistanceM: Double = 2000.0,
        val maxPaceSecPerKm: Int = 180,
        val minPaceSecPerKm: Int = 480,
        /** 步幅下限（厘米）。 */
        val strideCm: Int = 150,
        /** 摆动幅度（服务端字段 `swing`）。 */
        val swing: Int = 2
    )

    /** 轨迹形状。 */
    enum class Shape(val title: String, val hint: String) {
        /** 标准跑道（两直道 + 两半圆）。 */
        LANE("跑道", "按操场四百米跑道铺满，最像真实跑步"),
        /** 手绘。 */
        DRAW("手绘", "在图上画，按画的顺序连成轨迹"),
        /** 摇杆。 */
        JOYSTICK("摇杆", "手指推方向实时画轨迹"),
        /** 文字。 */
        TEXT("文字", "把一段文字画成轨迹"),
        /** 图片。 */
        IMAGE("图片", "选一张图，按轮廓画轨迹")
    }

    // ────────────────────────── 几何 ──────────────────────────

    /**
     * 第 [km] 公里的配速偏移（秒/公里），确定性伪随机：同一份种子 + 同一个公里数永远是同一个值。
     * 官方三条真实记录的每公里配速都不相同（5'30" vs 5'39"…），这就是它的来源。
     */
    internal fun kmPaceOffset(km: Int, jitterSec: Double, seed: Long): Double {
        if (jitterSec <= 0.0 || km < 0) return 0.0
        var v = (seed * 6364136223846793005L + (km + 17).toLong() * 1442695040888963407L)
        v = v xor (v ushr 33)
        v *= -0xae502812aa7333L
        v = v xor (v ushr 29)
        val r = ((v ushr 11).toDouble() / (1L shl 53).toDouble()).let { if (it < 0) -it else it }
        return (r * 2.0 - 1.0) * jitterSec
    }
    fun haversine(a: LatLng, b: LatLng): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val la1 = Math.toRadians(a.lat)
        val la2 = Math.toRadians(b.lat)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(la1) * cos(la2) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * r * Math.asin(min(1.0, sqrt(h)))
    }

    fun circle(center: LatLng, radiusM: Double, points: Int = 48): List<LatLng> {
        val n = max(8, points)
        val dLat = radiusM / 111320.0
        val dLng = radiusM / (111320.0 * cos(Math.toRadians(center.lat)))
        val out = ArrayList<LatLng>(n)
        for (i in 0 until n) {
            val a = 2 * PI * i / n
            out.add(LatLng(center.lat + dLat * sin(a), center.lng + dLng * cos(a)))
        }
        return out
    }

    /** 标准跑道：两条直道 + 两个半圆（400 米场：直道 84.39 米、半径 36.5 米）。 */
    fun lane(
        center: LatLng,
        radiusM: Double,
        straightM: Double = 84.39,
        points: Int = 96
    ): List<LatLng> {
        val r = max(3.0, radiusM)
        val half = max(0.0, straightM) / 2
        val per = 2 * straightM + 2 * PI * r
        val n = max(24, points)
        fun at(x: Double, y: Double): LatLng = LatLng(
            center.lat + y / 111320.0,
            center.lng + x / (111320.0 * cos(Math.toRadians(center.lat)))
        )
        val out = ArrayList<LatLng>(n)
        for (i in 0 until n) {
            val s = per * i / n
            when {
                s < straightM -> out.add(at(-r, -half + s))                       // 西侧直道，由南向北
                s < straightM + PI * r -> {                                       // 北端半圆
                    val a = PI * (1 - (s - straightM) / (PI * r))
                    out.add(at(r * cos(a), half + r * sin(a)))
                }
                s < 2 * straightM + PI * r -> out.add(at(r, half - (s - straightM - PI * r)))  // 东侧直道
                else -> {                                                         // 南端半圆
                    val a = PI + PI * (1 - (s - 2 * straightM - PI * r) / (PI * r))
                    out.add(at(r * cos(a), -half + r * sin(a)))
                }
            }
        }
        return out
    }

    fun polyline(points: List<LatLng>, loop: Boolean = true): List<LatLng> =
        if (loop && points.size >= 3) points + points.first() else points

    /**
     * 按形状给出路径。
     *
     * @param closeDrawn 手绘/文字/图片那一路要不要「首尾连起来」：
     *   图案（圆、星、心、花瓣）应该闭合；而**文字和图片轮廓不该闭合** ——
     *   闭合会在「最后一笔的终点」和「第一笔的起点」之间硬拉一条长直线，把字糊掉。
     */
    fun buildShape(
        shape: Shape,
        center: LatLng,
        radiusM: Double,
        drawn: List<LatLng> = emptyList(),
        closeDrawn: Boolean = true
    ): List<LatLng> = when {
        shape == Shape.LANE -> lane(center, radiusM)
        shape == Shape.DRAW && drawn.size >= 2 -> polyline(drawn, loop = closeDrawn)
        else -> circle(center, radiusM)
    }

    /**
     * 在围栏里摆一条跑道形（两直道 + 两半圆），尽量铺满围栏。
     *
     * 真实围栏是 6–8 个顶点的多边形（把整个操场框住），沿它跑出来是「七边形」，一眼假。
     * 这里按围栏外接框反推直道长度与半径，逐次缩小直到整圈都在围栏内。
     */
    fun stadiumInFence(
        fence: List<LatLng>,
        insetM: Double = 8.0,
        points: Int = 120,
        /** 跑入引线（米）；0 = 不要。默认 45，见 [withApproach]。 */
        entryM: Double = 45.0,
        /** 跑出引线（米）；0 = 不要。默认 35。 */
        exitM: Double = 35.0
    ): List<LatLng> {
        if (fence.size < 3) return emptyList()
        val cLat = fence.sumOf { it.lat } / fence.size
        val cLng = fence.sumOf { it.lng } / fence.size
        val center = LatLng(cLat, cLng)
        val mPerDegLat = 111320.0
        val mPerDegLng = 111320.0 * cos(Math.toRadians(cLat))

        var minE = Double.MAX_VALUE
        var maxE = -Double.MAX_VALUE
        var minN = Double.MAX_VALUE
        var maxN = -Double.MAX_VALUE
        for (p in fence) {
            val e = (p.lng - cLng) * mPerDegLng
            val n = (p.lat - cLat) * mPerDegLat
            if (e < minE) minE = e
            if (e > maxE) maxE = e
            if (n < minN) minN = n
            if (n > maxN) maxN = n
        }
        var radius = max(6.0, (maxE - minE) / 2 - insetM)
        var straight = max(10.0, (maxN - minN) - 2 * radius)

        repeat(14) {
            val ring = lane(center, radius, straight, points)
            if (ring.all { RunFence.pointInPolygon(it.lat, it.lng, fence) }) {
                // **这里不加引线**（2026-11-20 改）：引线必须加在「多圈展开之后」的整条路径首尾，
                // 引线现在由 buildPath 末尾统一加。
                return ring
            }
            straight *= 0.92
            radius *= 0.96
            if (straight < 10 || radius < 6) return emptyList()
        }
        return emptyList()
    }

    /**
     * 给环线首尾各接一段「跑入 / 跑出」引线（2026-11-19）。
     *
     * ## 为什么是斜 45°
     * 纯径向（从圆心往外拉）看起来像被一根绳子拽出去；而人从操场入口走进来，
     * 方向总是**斜的** —— 径向与切向各占一部分。这里取 π/4，效果最自然。
     *
     * ## 引线画在哪一侧
     * 起点取环线的第一个点，向外斜着延伸 [entryM]；终点同样。
     * 顺序是「引线点（由远及近）→ 环线 → 引线点（由近及远）」。
     *
     * @param entryM 跑入长度（米），0 = 不加
     * @param exitM 跑出长度（米），0 = 不加
     * @param points 每段引线的采样点数（默认 12，够平滑又不啰嗦）
     */
    fun withApproach(
        ring: List<LatLng>,
        center: LatLng,
        entryM: Double,
        exitM: Double,
        points: Int = 12
    ): List<LatLng> {
        // **只加一次**：进场地一次、出场地一次。
        //
        // 2026-11-19 修过一个真 bug：`buildPath` 把「整圈 + 引线」当成一个单元重复 N 次，
        // 于是**每一圈**都有跑入跑出，图上每 400 米就多一条从场外伸进来的斜线。
        // 现在引线只在最前面加一次（跑入）与最后面加一次（跑出），中间全是纯环线。
        //
        // **2026-11-20 与脚本同步**：`_work/sd_free_run.js` 以前用「固定 225° / 175° 直线」，
        // 与这里画出来的角度和点密度都不一样；现在它照这个方法逐行搬过去了
        // （`u^1.35` 渐变方向 + 法线转 60° + `u^1.15` + ±0.4 米抖动，`points = 12`）。
        // 改这里的公式必须同时改那边，否则 App 与脚本交上去的轨迹起手式又不一样。
        if (ring.isEmpty()) return ring
        val mPerDegLat = 111320.0
        val mPerDegLng = 111320.0 * cos(Math.toRadians(center.lat))

        /** 在 p 点处取「径向」与「切向」两个单位向量（米坐标）。 */
        fun axesAt(p: LatLng): Pair<Pair<Double, Double>, Pair<Double, Double>> {
            val dx = (p.lng - center.lng) * mPerDegLng
            val dy = (p.lat - center.lat) * mPerDegLat
            val d = hypot(dx, dy)
            if (d < 1e-6) return (1.0 to 0.0) to (0.0 to 1.0)
            val rx = dx / d
            val ry = dy / d
            return (rx to ry) to (-ry to rx)
        }

        fun offset(p: LatLng, ux: Double, uy: Double, meters: Double): LatLng =
            LatLng(
                p.lat + uy * meters / mPerDegLat,
                p.lng + ux * meters / mPerDegLng
            )

        val out = ArrayList<LatLng>(ring.size + 2 * points)

        // 跑入：从远处斜着走进来
        // 距离用 u^1.35（近处点更密 = 像在减速）；方向从「偏径向」渐变到「偏切向」
        // （人靠近跑道时，走的方向会自然贴向跑道走向，而不是直挺挺撞进去）
        if (entryM > 0.5) {
            val head = ring.first()
            val (radial, tangent) = axesAt(head)
            val lead = ArrayList<LatLng>(points)
            for (i in points downTo 1) {
                val u = i.toDouble() / points          // 1 = 最远，1/points = 最近
                val dist = entryM * Math.pow(u, 1.35)
                // 远处偏径向（0.75 径向 + 0.25 切向 → 斜 45° 左右），近处偏切向
                val w = 0.75 - 0.30 * (1.0 - u)
                val ux = radial.first * w + tangent.first * (1.0 - w)
                val uy = radial.second * w + tangent.second * (1.0 - w)
                val norm = hypot(ux, uy).coerceAtLeast(1e-6)
                lead.add(offset(head, ux / norm, uy / norm, dist))
            }
            out.addAll(lead)
        }

        out.addAll(ring)

        // 跑出：从环线**最后一点**往外斜着走（不是从固定拐角 —— 那样会在图上拉一条横穿操场的直线）
        // 跑出（2026-11-19 按用户要求重写）：从环线**最后一点**出发，
        // 方向 = **跑道法线再偏 60° 朝左下**，并带微小抖动。
        //
        // 上一版用「径向 0.45 + 切向 0.55」混合，画出来几乎水平向西（175°），
        // 用户截图指出「跑出没有朝左下角」。这次按法线算：
        //   末点在左直道 → 法线朝西 (-1,0) → 逆时针转 60° → (-0.5,-0.866) = 西南 ✓
        if (exitM > 0.5) {
            val tail = ring.last()
            val (radial, _) = axesAt(tail)
            val a60 = Math.toRadians(60.0)
            val baseX = radial.first * cos(a60) - radial.second * sin(a60)
            val baseY = radial.first * sin(a60) + radial.second * cos(a60)
            for (i in 1..points) {
                val u = i.toDouble() / points
                val dist = exitM * Math.pow(u, 1.15)
                // 微小抖动（±0.4 米，越往外越明显）：走出去那几步本来就不直
                val jitter = Math.sin(i * 2.7) * 0.4 * u
                // 抖动加在「垂直方向」上，不改变主方向
                val nx = -baseY
                val ny = baseX
                out.add(offset(tail, baseX + nx * jitter / exitM, baseY + ny * jitter / exitM, dist))
            }
        }
        return out
    }

    /** 把一圈点朝形心收缩 [insetM] 米（没有围栏时的兜底）。 */
    fun insetRing(ring: List<LatLng>, insetM: Double): List<LatLng> {
        if (ring.isEmpty() || insetM <= 0) return ring
        val cLat = ring.sumOf { it.lat } / ring.size
        val cLng = ring.sumOf { it.lng } / ring.size
        val mPerDegLat = 111320.0
        val mPerDegLng = 111320.0 * cos(Math.toRadians(cLat))
        return ring.map { p ->
            val dx = (p.lng - cLng) * mPerDegLng
            val dy = (p.lat - cLat) * mPerDegLat
            val d = hypot(dx, dy)
            if (d <= insetM || d < 1e-9) LatLng(cLat, cLng)
            else {
                val k = (d - insetM) / d
                LatLng(cLat + dy * k / mPerDegLat, cLng + dx * k / mPerDegLng)
            }
        }
    }

    /** 沿环线铺满目标距离：多圈叠加，每圈加一点横向错位（才是真实轨迹的样子）。 */
    /**
     * 把跑道环线「拉」到经过若干打卡点附近，而不是把打卡点直接连成多边形。
     *
     * 为什么要这样：直接按打卡点连起来，跑出来是个**菱形**（四点连线），一眼假；
     * 真实轨迹是绕操场一圈、只是恰好在四个角附近经过。做法是：
     *   1. 找环线上离该点最近的那一点；
     *   2. 把这一点朝打卡点方向拉（最多拉到重合）；
     *   3. 对环线做几轮邻点平滑，把拉出来的尖角磨圆。
     *
     * @param maxPull 单次最多拉多少比例（1.0 = 直接拉到点上）
     */
    fun pullRingToPoints(
        ring: List<LatLng>,
        points: List<LatLng>,
        maxPull: Double = 0.85,
        smoothPasses: Int = 6
    ): List<LatLng> {
        if (ring.size < 8 || points.isEmpty()) return ring
        val out = ArrayList<LatLng>(ring)
        for (pt in points) {
            // 找最近的环线点
            var bestIdx = -1
            var bestD = Double.MAX_VALUE
            for (i in out.indices) {
                val d = haversine(out[i], pt)
                if (d < bestD) { bestD = d; bestIdx = i }
            }
            if (bestIdx < 0) continue
            // 朝打卡点拉（按比例，留下圆角）
            val cur = out[bestIdx]
            out[bestIdx] = LatLng(
                cur.lat + (pt.lat - cur.lat) * maxPull,
                cur.lng + (pt.lng - cur.lng) * maxPull
            )
        }
        // 邻点平滑：把被拉出的尖角磨圆，回到「跑道」的样子
        repeat(smoothPasses) {
            val next = ArrayList<LatLng>(out.size)
            for (i in out.indices) {
                val a = out[(i - 1 + out.size) % out.size]
                val b = out[i]
                val c = out[(i + 1) % out.size]
                next.add(
                    LatLng(
                        (a.lat + 2 * b.lat + c.lat) / 4.0,
                        (a.lng + 2 * b.lng + c.lng) / 4.0
                    )
                )
            }
            for (i in out.indices) out[i] = next[i]
        }
        return out
    }

    fun buildPath(loop: List<LatLng>, cfg: Config): List<LatLng> {
        if (loop.size < 3) return loop
        var loopLen = 0.0
        for (i in loop.indices) loopLen += haversine(loop[i], loop[(i + 1) % loop.size])
        if (loopLen <= 1) return loop
        // 环线要铺的长度 = 目标 - 跑入 - 跑出（引线最后单独加）。
        // 只留 2% 余量：余量太大时多出来的圈数会盖过引线，模拟走完目标距离时
        // 引线一点都走不到 —— 等于「没有跑入跑出」。
        val ringNeed = (cfg.targetDistanceM - cfg.entryM - cfg.exitM).coerceAtLeast(100.0)
        val need = ringNeed * 1.02
        val laps = max(1, ceil(need / loopLen).toInt())
        val out = ArrayList<LatLng>(loop.size * laps)
        for (l in 0 until laps) {
            for (i in loop.indices) {
                val p = loop[i]
                val prev = loop[(i - 1 + loop.size) % loop.size]
                val next = loop[(i + 1) % loop.size]
                val tx = next.lng - prev.lng
                val ty = next.lat - prev.lat
                val len = sqrt(tx * tx + ty * ty)
                if (len <= 1e-12) {
                    out.add(p)
                    continue
                }
                val nx = -ty / len
                val ny = tx / len
                val phase = 2 * PI * (i.toDouble() / loop.size)
                // 每圈固定错位 0.6–1.8 米：多圈互相压着，而不是完全重合
                // 每圈横向错位 2.0–5.0 米：官方截图里三圈是三根分开的线，不是同一根
                val lapShift = 2.0 + (l % 4) * 0.9
                val w = cfg.wanderAmpM *
                    (0.55 * sin(3 * phase + l * 0.7) + 0.30 * sin(11 * phase + l * 1.3)) + lapShift
                out.add(
                    LatLng(
                        p.lat + ny * w / 111320.0,
                        p.lng + nx * w / (111320.0 * cos(Math.toRadians(p.lat)))
                    )
                )
            }
        }
        // ── 跑入 / 跑出**只加一次**（2026-11-20 修）──
        //
        // 以前引线是加在 `loop`（单圈）上的，而这里把 `loop` 整条重复 N 圈 ——
        // 于是**每一圈都跑进来、跑出去**，轨迹图上左侧甩出好几条横线（用户截图指出）。
        //
        // 真实跑步是：从场外走进来一次 → 绕 N 圈 → 走出去一次。
        // 所以引线必须加在**多圈展开之后**的整条路径首尾。
        if (out.size >= 3 && (cfg.entryM > 0.5 || cfg.exitM > 0.5)) {
            var cLat = 0.0
            var cLng = 0.0
            for (q in out) { cLat += q.lat; cLng += q.lng }
            cLat /= out.size
            cLng /= out.size
            return withApproach(out, LatLng(cLat, cLng), cfg.entryM, cfg.exitM)
        }
        return out
    }

    // ────────────────────────── 采样 ──────────────────────────

    /**
     * 沿 [path] 生成采样序列与派生数据。
     *
     * @param fence 非空时把每个采样点约束在界内（离边界 ≥1.5 米）
     */
    fun simulate(
        path: List<LatLng>,
        cfg: Config = Config(),
        /**
         * 第一个采样点的时刻（毫秒）。
         *
         * **默认取「现在」，不是 0**：采样点的 `collectTime/createTime` 会原样交给服务端，
         * 默认 0 的话交上去是一批 1970-01-01 的时间戳（自由跑那条路以前就这样，
         * 而阳光跑那条路传的是真实时间 —— 同一个 App 两套口径）。
         * 测试里要可复现就显式传一个固定值。
         */
        startMs: Long = System.currentTimeMillis(),
        fence: List<LatLng> = emptyList()
    ): Result {
        if (path.size < 2) return empty(distance = 0.0)

        // **入场 / 出场**（2026-10-29 用户给的官方截图）：官方记录里轨迹不是从跑道正中开始 ——
        // 有一条从场外斜插进来的线，跑完还会甩出去几步。这里在起点前接一段、终点后接一段；
        // 给了围栏就逐点校验，出界就缩短，绝不把点甩到围栏外（服务端会判无效）。
        val walk: List<LatLng> = if (cfg.entryExit)
            RunEntry.decorate(path, fence, cfg.entryM, cfg.exitM, cfg.seed)
        else path
        val p2 = walk   // 下面一律用 p2（含入场/出场）

        val cum = DoubleArray(p2.size)
        for (i in 1 until p2.size) cum[i] = cum[i - 1] + haversine(p2[i - 1], p2[i])
        val total = cum.last()
        if (total <= 0) return empty(distance = 0.0)

        val dist = min(cfg.targetDistanceM, total)
        val paceMid = (cfg.paceMinSec + cfg.paceMaxSec) / 2.0
        val cadMid = (cfg.cadenceMin + cfg.cadenceMax) / 2.0
        val strideMid = if (cfg.strideMinM > 0 && cfg.strideMaxM > 0)
            (cfg.strideMinM + cfg.strideMaxM) / 2.0 else 0.0

        val rng = Mulberry32(cfg.seed)
        val samples = ArrayList<Sample>()
        var moved = 0.0
        var elapsed = 0.0
        var noiseE = rng.nextGauss() * cfg.noiseSigma * 0.35
        // 偶发漂移状态（2026-11-19）：driftLeft>0 表示正在漂移段里
        var driftLeft = 0
        var driftHalf = 0
        var driftE = 0.0
        var driftN = 0.0
        var noiseN = rng.nextGauss() * cfg.noiseSigma * 0.35
        var paceState = 0.0
        var cadenceState = 0.0
        var stepAccum = 0.0
        var stepRecorded = 0
        var prevSpeed = (1000.0 / paceMid) * 0.82
        var degradedFor = 0.0
        var paused = false
        var pauseCount = 0
        var pauseTimesMs = 0L

        while (moved < dist && samples.size < 20000) {
            // sampleSec 是 public 配置项，传 0 / 负数时 `coerceIn(0.72, sampleSec*1.28)` 的上界会
            // 比下界还小，Kotlin 直接抛 IllegalArgumentException（Cannot coerce value to an empty range）。
            // 先把下界夹到 >=1 秒，异常输入就退化成「1 秒一个点」而不是崩。
            val sampleSec: Double = if (cfg.sampleSec >= 1.0) cfg.sampleSec.toDouble() else 1.0
            val dt = (sampleSec * (1.0 + rng.nextGauss() * 0.08)).coerceIn(0.72, sampleSec * 1.28)
            val progress = moved / dist
            val warmup = 0.91 + 0.09 * smoothstep((progress / 0.08).coerceIn(0.0, 1.0))
            val fatigue = 1.0 - 0.055 * smoothstep(((progress - 0.68) / 0.32).coerceIn(0.0, 1.0))
            val turn = turnSeverity(p2, cum, moved, 14.0)
            val turnFactor = 1.0 - 0.09 * turn

            // 配速区间是硬约束：先把 AR(1) 的配速夹进 [min,max]，再换成速度
            val rho = Math.exp(-dt / 22.0)
            paceState = rho * paceState + sqrt(1 - rho * rho) * 0.035 * rng.nextGauss()
            // **每公里配速抖动**（2026-10-30 用户要求）：官方三条真实记录的每公里配速都不一样
            // （5'30" vs 5'39"、5'36" vs 5'35"、5'12" vs 6'03"）。这里按「第几公里」给一个
            // 确定性偏移（±kmPaceJitterSec 秒/公里），同一份种子每次一样，便于对账。
            val kmIdx = (moved / 1000.0).toInt()
            val kmOff = kmPaceOffset(kmIdx, cfg.kmPaceJitterSec, cfg.seed)
            val paceSec = (paceMid * warmup * fatigue * turnFactor * (1 + paceState) + kmOff)
                .coerceIn(cfg.paceMinSec.toDouble(), cfg.paceMaxSec.toDouble())
            val desired = 1000.0 / paceSec
            val maxDelta = 0.42 * dt
            val speed = desired.coerceIn(max(0.0, prevSpeed - maxDelta), prevSpeed + maxDelta).coerceIn(0.0, 7.5)

            var delta = speed * dt
            if (moved + delta > dist) delta = dist - moved
            if (delta <= 0) break
            moved += delta
            elapsed += dt

            // 弱信号段（EasyRun 的 degradedFor）：6–28 秒精度变差
            if (degradedFor <= 0) {
                if (rng.next() < cfg.degradeRatePerSec * dt) degradedFor = 6.0 + 22.0 * rng.next()
            } else degradedFor -= dt
            val weak = degradedFor > 0

            val sigma = cfg.noiseSigma * (if (weak) 1.35 else 1.0)
            val clampM = cfg.maxOffsetM * (if (weak) 1.35 else 1.0)
            val accBase = cfg.accuracyBase * (if (weak) 1.45 else 1.0)

            // 相关噪声：这次的偏移 = ρ·上次 + 新噪声
            val gpsRho = Math.exp(-dt / cfg.correlationSecs)
            noiseE = gpsRho * noiseE + sqrt(1 - gpsRho * gpsRho) * sigma * rng.nextGauss()
            noiseN = gpsRho * noiseN + sqrt(1 - gpsRho * gpsRho) * sigma * rng.nextGauss()
            val mag = hypot(noiseE, noiseN)
            if (mag > clampM && mag > 0) {
                noiseE = noiseE / mag * clampM
                noiseN = noiseN / mag * clampM
            }

            // 偶发漂移（2026-11-19）：平滑噪声之上再叠一层「突然偏出去再回来」
            // 段内前一半朝外、后一半朝回 —— 画出来是一进一出的小折返（用户手绘图上的分叉）
            if (driftLeft > 0) {
                driftLeft--
                val back = if (driftLeft < driftHalf) -1.0 else 1.0
                noiseE += driftE * back
                noiseN += driftN * back
            } else if (cfg.driftRatePerSec > 0 && rng.next() < cfg.driftRatePerSec * dt) {
                driftLeft = 1 + (rng.next() * 2).toInt()
                driftHalf = driftLeft / 2
                val ang = rng.next() * 2.0 * Math.PI
                val magDrift = (0.8 + rng.next() * 1.2) * (if (weak) 1.5 else 1.0)
                driftE = cos(ang) * magDrift
                driftN = sin(ang) * magDrift
            }

            // 每圈随机抖动（2026-11-19）：跑完一圈后整体往外挪一点，让多圈的线不完全重合。
            //
            // 真实跑步五圈几乎不会踩在同一条线上（人本来就会飘），而完全重合的同心线
            // **是最好认出来的一种假**。偏移量取 cfg.lapJitterM（默认 1.2 米），
            // 方向沿该点的径向 —— 也就是每圈都比上一圈稍微出一点点。
            val cleanRaw = pointAt(p2, cum, moved)
            val lapLen = if (cum.isNotEmpty()) cum.last() else 0.0
            val lapNo = if (lapLen > 1.0) (moved / lapLen).toInt() else 0
            val clean = if (cfg.lapJitterM > 0 && lapNo > 0) {
                // 中心：路径外接框的中心（跑道环的中心）
                var minLat = Double.MAX_VALUE
                var maxLat = -Double.MAX_VALUE
                var minLng = Double.MAX_VALUE
                var maxLng = -Double.MAX_VALUE
                for (q in p2) {
                    if (q.lat < minLat) minLat = q.lat
                    if (q.lat > maxLat) maxLat = q.lat
                    if (q.lng < minLng) minLng = q.lng
                    if (q.lng > maxLng) maxLng = q.lng
                }
                val cLat = (minLat + maxLat) / 2.0
                val cLng = (minLng + maxLng) / 2.0
                val mLat = 111320.0
                val mLng = 111320.0 * cos(Math.toRadians(cLat))
                val dx = (cleanRaw.lng - cLng) * mLng
                val dy = (cleanRaw.lat - cLat) * mLat
                val d = hypot(dx, dy)
                if (d < 1e-6) cleanRaw
                else {
                    // 每圈偏移不同（用圈号做种子，圈与圈的偏移不重复）
                    val shift = cfg.lapJitterM * lapNo * (0.8 + 0.4 * ((lapNo * 37) % 10) / 10.0)
                    val k = (d + shift) / d
                    LatLng(cLat + dy * k / mLat, cLng + dx * k / mLng)
                }
            } else cleanRaw
            val mPerDegLng = 111320.0 * cos(Math.toRadians(clean.lat))

            // ── 中途暂停（跑 N 米停 T 秒）──
            //
            // 这段以前**根本没实现**：Config 里有 pauseAtM/pauseSec，simulate 却只声明了一个没人用的
            // `paused` 变量，Result 的 pauseCount/pauseTimesMs 恒为 0 —— 界面上填了「2000 米处停 60 秒」
            // 提交上去也看不出来。现在按「原地静止」插点：
            //   · 位置钉在跨过 pauseAtM 时的那个轨迹点上（不跟 GPS 噪声漂，静止就该不动）；
            //   · 时间照常推进，按采样间隔每拍加一个 steps=0 的点；
            //   · 暂停期间不计里程、不计步数；恢复后速度从低速重新加速。
            // 上限 [MAX_PAUSE_SEC] = 服务端规则 suspendTime（120 秒），超了会被判静止异常。
            if (!paused && cfg.pauseSec > 0 && cfg.pauseAtM > 0 && moved >= cfg.pauseAtM) {
                paused = true
                val hold = cfg.pauseSec.coerceIn(1, MAX_PAUSE_SEC)
                val stepS = max(1.0, sampleSec)
                var held = 0.0
                while (held < hold - 1e-9 && samples.size < 20000) {
                    val dd = min(stepS, hold - held)
                    held += dd
                    elapsed += dd
                    samples.add(
                        Sample(
                            lat = clean.lat,
                            lng = clean.lng,
                            tMs = startMs + (elapsed * 1000).toLong(),
                            // 静止时精度通常更好（手机放兜里不动），给一个 1.2~3 米的值
                            acc = (accBase * (0.9 + Math.abs(rng.nextGauss()) * 0.25)).coerceIn(1.5, 6.0),
                            steps = 0
                        )
                    )
                }
                pauseTimesMs += (hold * 1000).toLong()
                pauseCount += 1
                // 恢复起步的速度从「允许的最慢配速」起，再逐拍加速到目标 ——
                // 如果从 1.2 m/s（约 13.9 分钟/公里）起，前几拍的配速会超出学校规则的慢速上限
                // （minPace 480 秒/公里 = 8 分钟/公里），服务端会判「配速异常」。
                prevSpeed = 1000.0 / cfg.paceMaxSec.coerceAtLeast(60)
            }

            var lat = clean.lat + noiseN / 111320.0
            var lng = clean.lng + noiseE / mPerDegLng

            // 围栏约束：噪声缩回 → 朝质心收 → 兜底质心
            if (fence.size >= 3) {
                var k = 1.0
                var ok = false
                while (k >= 0.0) {
                    val tLat = clean.lat + noiseN * k / 111320.0
                    val tLng = clean.lng + noiseE * k / mPerDegLng
                    if (safeInside(tLat, tLng, fence)) {
                        lat = tLat; lng = tLng; ok = true; break
                    }
                    k -= 0.2
                }
                if (!ok) {
                    val cLat = fence.sumOf { it.lat } / fence.size
                    val cLng = fence.sumOf { it.lng } / fence.size
                    var f = 1.0
                    var tries = 0
                    while (tries < 60) {
                        f *= 0.96
                        val tLat = cLat + (clean.lat - cLat) * f
                        val tLng = cLng + (clean.lng - cLng) * f
                        if (safeInside(tLat, tLng, fence)) { lat = tLat; lng = tLng; break }
                        tries++
                    }
                    if (tries >= 60) { lat = cLat; lng = cLng }
                }
            }

            // 步频/步幅：给了步幅区间就按「步幅 = 速度(m/min) ÷ 步频」反推，再夹进步频区间
            // 抖动幅度由 `cfg.cadenceJitter` 控制（默认 1.8 步/分；调大曲线更起伏）
            val cadRho = Math.exp(-dt / 12.0)
            val jitter = if (cfg.cadenceJitter.isFinite() && cfg.cadenceJitter >= 0.0) cfg.cadenceJitter else 1.8
            cadenceState = cadRho * cadenceState + sqrt(1 - cadRho * cadRho) * jitter * rng.nextGauss()
            // 步幅抖动（2026-10-30）：每段在区间内小幅变动（官方 strideList 每段都不一样）
            var sj = 1.0
            if (cfg.strideJitterM > 0.0) {
                sj = 1.0 + cfg.strideJitterM * (rng.next() * 2.0 - 1.0)
            }
            // **当前跑到哪一段**（2026-11-20 分圈参数）：设了的那几项覆盖整体值，
            // 没设的仍走整体。`moved` 是累计已跑距离（米）。
            val lapNow = if (cfg.lapCfgs.isEmpty()) null
                         else cfg.lapCfgs.firstOrNull { it.contains(moved) }
            val cadLo = (lapNow?.cadence ?: cfg.cadenceMin).toDouble()
            val cadHi = (lapNow?.cadence ?: cfg.cadenceMax).toDouble()
            val strideTarget = lapNow?.strideM ?: strideMid
            val strideNow = if (strideTarget > 0)
                (strideTarget * sj + cadenceState * 0.004)
                    .coerceIn(
                        lapNow?.strideM?.times(0.96) ?: cfg.strideMinM,
                        lapNow?.strideM?.times(1.04) ?: cfg.strideMaxM
                    )
            else 0.0
            val cad = if (speed > 0.2) {
                val raw = if (strideNow > 0) speed * 60.0 / strideNow else cadMid + cadenceState + turn * 1.5
                raw.coerceIn(cadLo, cadHi)
            } else cadMid
            if (speed > 0.2) stepAccum += cad / 60.0 * dt

            // 这一拍新增了几步（整数）：提交时要按段汇总，步频曲线才有起伏（否则会摊成一条直线）
            val stepWhole = Math.round(stepAccum).toInt()
            val stepDelta = (stepWhole - stepRecorded).coerceAtLeast(0)
            stepRecorded = stepWhole

            samples.add(
                Sample(
                    lat = lat,
                    lng = lng,
                    tMs = startMs + (elapsed * 1000).toLong(),
                    acc = (accBase * (0.88 + Math.abs(rng.nextGauss()) * 0.16)).coerceIn(1.8, 16.0),
                    steps = stepDelta
                )
            )
            prevSpeed = speed
        }

        if (samples.size < 2) return empty(distance = 0.0)
        val durationS = max(1, Math.round(elapsed).toInt())
        val stepCount = max(1, Math.round(stepAccum).toInt())
        val stride = dist / stepCount

        // 分段：每 200 米一段，段内配速/步频/步幅都在区间内小幅摆动
        val segs = max(1, ceil(dist / SEGMENT_M).toInt())
        val paceSeg = ArrayList<Int>(segs)
        val stepSeg = ArrayList<Int>(segs)
        val strideSeg = ArrayList<Int>(segs)
        // **分段从实际采样点统计**（2026-10-30 改）：以前这三个数组是拿 paceMid/cadMid 反推的公式值，
        // 与轨迹本身脱节 —— 每公里配速抖动、步幅抖动都体现不出来。现在按走过的距离切 200 米段，
        // 用真实耗时/步数算出段配速、段步频、段步幅。
        var segStartMs = samples.firstOrNull()?.tMs ?: startMs
        var segDist = 0.0
        var segSteps = 0
        var segIdx = 0
        for (k in 1 until samples.size) {
            segDist += RunFence.haversine(samples[k - 1].lat, samples[k - 1].lng, samples[k].lat, samples[k].lng)
            segSteps += samples[k].steps
            val last = k == samples.size - 1
            if (segDist >= (segIdx + 1) * SEGMENT_M || last) {
                val len = max(1.0, segDist - segIdx * SEGMENT_M)
                val durSeg = max(1.0, (samples[k].tMs - segStartMs) / 1000.0)
                val steps = max(1, segSteps)
                paceSeg.add(Math.round(durSeg / (len / 1000.0)).toInt().coerceIn(cfg.paceMinSec, cfg.paceMaxSec))
                stepSeg.add(Math.round(steps / durSeg * 60.0).toInt().coerceIn(cfg.cadenceMin, cfg.cadenceMax))
                strideSeg.add(Math.round(len / steps * 100).toInt())
                segIdx++
                segStartMs = samples[k].tMs
                segSteps = 0
            }
        }

        return Result(
            samples = samples,
            distanceM = dist,
            durationS = durationS,
            kcalOverride = cfg.kcalOverride,
            // 热量抖动按它派生（2026-11-20）：**必须传**，不然永远是默认种子、
            // 每次提交的千卡都是同一个数（那正是我们要消掉的机器痕迹）
            seed = cfg.seed,
            stepCount = stepCount,
            strideM = stride,
            paceSegments = paceSeg,
            stepSegments = stepSeg,
            strideSegments = strideSeg,
            pauseCount = pauseCount,
            pauseTimesMs = pauseTimesMs
        )
    }

    // ────────────────────────── 工具 ──────────────────────────

    private fun empty(distance: Double) =
        Result(emptyList(), distance, 0, 0, 0.0, emptyList(), emptyList(), emptyList())

    /** 在累计长度 [cum] 上找距离 [target] 处的点（线性插值）。 */
    private fun pointAt(path: List<LatLng>, cum: DoubleArray, target: Double): LatLng {
        if (target <= 0) return path.first()
        if (target >= cum.last()) return path.last()
        var lo = 0
        var hi = path.size - 1
        while (lo < hi - 1) {
            val mid = (lo + hi) / 2
            if (cum[mid] <= target) lo = mid else hi = mid
        }
        val span = cum[hi] - cum[lo]
        if (span <= 1e-9) return path[lo]
        val k = (target - cum[lo]) / span
        val a = path[lo]
        val b = path[hi]
        return LatLng(a.lat + (b.lat - a.lat) * k, a.lng + (b.lng - a.lng) * k)
    }

    /** 平滑阶跃：起步加速 / 后段掉速的过渡。 */
    fun smoothstep(t: Double): Double {
        val x = t.coerceIn(0.0, 1.0)
        return x * x * (3 - 2 * x)
    }

    /** 转弯强度 0..1：±[win] 米内的方向变化与 90° 的比值。 */
    fun turnSeverity(path: List<LatLng>, cum: DoubleArray, d: Double, win: Double): Double {
        if (path.size < 3) return 0.0
        val a = pointAt(path, cum, (d - win).coerceAtLeast(0.0))
        val b = pointAt(path, cum, d)
        val c = pointAt(path, cum, (d + win).coerceAtMost(cum.last()))
        val h1 = Math.atan2(b.lat - a.lat, b.lng - a.lng)
        val h2 = Math.atan2(c.lat - b.lat, c.lng - b.lng)
        var diff = Math.abs(h2 - h1)
        if (diff > PI) diff = 2 * PI - diff
        return (diff / (PI / 2)).coerceIn(0.0, 1.0)
    }

    /** 在界内且离边界至少 [marginM] 米。 */
    private fun safeInside(lat: Double, lng: Double, fence: List<LatLng>, marginM: Double = 1.5): Boolean {
        if (!RunFence.pointInPolygon(lat, lng, fence)) return false
        return RunFence.distanceToPolygon(lat, lng, fence) >= marginM
    }

    /** 机审口径自检：返回不通过的项（空表 = 全过）。 */
    fun audit(r: Result, limit: Limits = Limits()): List<String> {
        val bad = ArrayList<String>()
        if (r.distanceM <= 0) {
            bad.add("距离是 0")
            return bad
        }
        if (r.distanceM < limit.minDistanceM) {
            bad.add("距离 " + Math.round(r.distanceM) + " 米，低于本学期要求的 " + limit.minDistanceM + " 米")
        }
        val pace = r.avgPaceSecPerKm
        if (pace < limit.maxPaceSecPerKm || pace > limit.minPaceSecPerKm) {
            bad.add("平均配速 " + pace + " 秒/公里，超出本学期区间 " +
                limit.maxPaceSecPerKm + "–" + limit.minPaceSecPerKm + " 秒/公里")
        }
        if (r.strideM < 0.78 || r.strideM > 1.60) {
            bad.add("步幅 " + "%.2f".format(r.strideM) + " 米，超出 0.78–1.60")
        }
        val cad = if (r.durationS > 0) r.stepCount * 60.0 / r.durationS else 0.0
        if (cad < 110 || cad > 210) bad.add("步频 " + Math.round(cad) + " 步/分，超出 110–210")
        var maxV = 0.0
        for (i in 1 until r.samples.size) {
            val dt = (r.samples[i].tMs - r.samples[i - 1].tMs) / 1000.0
            if (dt <= 0) continue
            val d = haversine(
                LatLng(r.samples[i - 1].lat, r.samples[i - 1].lng),
                LatLng(r.samples[i].lat, r.samples[i].lng)
            )
            val v = d / dt
            if (v > maxV) maxV = v
        }
        if (maxV > 6.5) bad.add("最大瞬时速度 " + "%.1f".format(maxV) + " m/s，超过 6.5（会被判瞬移）")
        return bad
    }

    /** 可复现的伪随机（同一 seed 出同一套数据）。 */
    private class Mulberry32(seed: Long) {
        private var state: Long = seed and 0xFFFFFFFFL

        fun next(): Double {
            state += 0x6D2B79F5L
            var t = state
            t = (t xor (t ushr 15)) * (t or 1L)
            t = t xor (t + (t xor (t ushr 7)) * (t or 61L))
            return (((t xor (t ushr 14)) and 0xFFFFFFFFL).toDouble()) / 4294967296.0
        }

        /** 标准正态（Box–Muller）：GPS 噪声要用正态，不用均匀。 */
        fun nextGauss(): Double {
            var u = next()
            if (u < 1e-12) u = 1e-12
            val v = next()
            return sqrt(-2.0 * Math.log(u)) * cos(2 * PI * v)
        }
    }
}
