package com.haut.assistant.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat

/**
 * 读本机真实位置。
 *
 * ## 为什么用 LocationManager 而不是 FusedLocationProvider
 *
 * 不想为了一个经纬度引入 Google Play Services（这个 App 本来是给人用的，
 * 装 GMS 的国产机不多）。`getLastKnownLocation` 够用：查附近店铺只要一个粗坐标。
 *
 * ## 拿不到就回 null，不编
 *
 * 界面上的默认值是学校坐标（莲花街校区），但那只是**默认值**——
 * 真定位成功会覆盖它；定位失败就保留默认值，**不会假装「已定位到当前位置」**。
 */
object Locate {

    /** 两个校区的坐标。**默认用莲花街**。 */
    data class Campus(val name: String, val lat: String, val lng: String)

    val LIANHUAJIE = Campus("莲花街校区", "34.8300", "113.5500")
    val SONGSHANLU = Campus("嵩山路校区", "34.7205", "113.6182")

    val ALL = listOf(LIANHUAJIE, SONGSHANLU)

    /** 按名字找校区。认不出回 [LIANHUAJIE]。 */
    fun campusOf(name: String?): Campus {
        val n = (name ?: "").trim()
        if (n.isEmpty()) return LIANHUAJIE
        return ALL.firstOrNull { n == it.name || n.contains(it.name.replace("校区", "")) }
            ?: LIANHUAJIE
    }

    /** 有没有定位权限（精确定位或粗略定位任一即可）。 */
    fun hasPermission(ctx: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED ||
            coarse == PackageManager.PERMISSION_GRANTED
    }

    /**
     * 取最近一次已知位置。拿不到回 null。
     *
     * 依次试 GPS → 网络 → 被动。都空就是拿不到 —— **不猜**。
     */
    @SuppressLint("MissingPermission")
    fun lastKnown(ctx: Context): Pair<Double, Double>? {
        if (!hasPermission(ctx)) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var best: Location? = null
        for (p in providers) {
            val loc = try {
                if (!lm.isProviderEnabled(p)) null else lm.getLastKnownLocation(p)
            } catch (e: Exception) {
                null
            } ?: continue
            if (best == null || loc.time > best.time) best = loc
        }
        val l = best ?: return null
        return l.latitude to l.longitude
    }

    /** 格式化成 4 位小数（正好够用，也不会把精度吹大）。 */
    fun fmt(v: Double): String = String.format(java.util.Locale.ROOT, "%.4f", v)
}
