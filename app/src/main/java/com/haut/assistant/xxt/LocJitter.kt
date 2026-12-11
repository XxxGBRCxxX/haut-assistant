package com.haut.assistant.xxt

import kotlin.math.cos
import kotlin.random.Random

/**
 * 位置签到的坐标微调（2026-12-11）。
 *
 * ## 为什么要在 8 米里抖一下
 *
 * 同一门课、同一个坐标、每次签到都是**一模一样**的六位小数，在服务端看来像机器：
 * 真人站在教室里，GPS 每次都会差几米。参考实现（xuexitong 的 `location_jitter_m`）
 * 默认也是这个量级，足够让坐标「像人」，又不会抖出签到范围。
 *
 * ## 抖多少
 *
 * 默认半径 [RADIUS_M] = 8 米：教室/操场的签到范围通常是 50~200 米，
 * 8 米连边都不会碰到；但足以让小数位每次都不同。
 *
 * ## 坐标系
 *
 * **不做坐标系转换**：传进来的就是服务端要的那套（超星用 BD-09）。
 * 这里只做「在原地几米内随机挪一点」，换算用「纬度 1 度 ≈ 111320 米」，
 * 经度按 `cos(lat)` 收缩 —— 在郑州（北纬 34.8°）经度 1 度约 91 公里，
 * 不收缩的话东西方向会抖出 1.2 倍。
 */
object LocJitter {

    /** 默认抖动半径（米）。 */
    const val RADIUS_M: Double = 8.0

    /** 纬度 1 度约多少米（够用的近似）。 */
    private const val M_PER_DEG = 111_320.0

    /**
     * 在原地 [radiusM] 米内随机挪一点。
     *
     * @return `(lat, lon)`，都保留 **6 位小数**（超星收这个精度）
     */
    fun shift(
        lat: Double,
        lon: Double,
        radiusM: Double = RADIUS_M,
        rnd: Random = Random.Default
    ): Pair<String, String> {
        if (radiusM <= 0.0 || !lat.isFinite() || !lon.isFinite()) {
            return fmt(lat) to fmt(lon)
        }
        val dLat = rnd.nextDouble(-radiusM, radiusM) / M_PER_DEG
        // 越靠北，同样的米数对应的经度越大；cos(60°)=0.5 时经度要多走一倍
        val scale = cos(Math.toRadians(lat)).let { if (it < 0.1) 0.1 else it }
        val dLon = rnd.nextDouble(-radiusM, radiusM) / (M_PER_DEG * scale)
        return fmt(lat + dLat) to fmt(lon + dLon)
    }

    private fun fmt(v: Double): String = String.format(java.util.Locale.US, "%.6f", v)
}
