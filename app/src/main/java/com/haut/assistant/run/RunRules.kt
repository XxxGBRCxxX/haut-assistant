package com.haut.assistant.run

import org.json.JSONObject

/**
 * 本学期跑步规则（`run/querySunRunAbstractInfoV2` 的 `schoolDemandRule`）。
 *
 * 服务端一共下发 27 个字段，我们以前只用了 5 个（minDistance / pace 上下限 / stiff）。
 * 这里把有意义的都解出来 —— 界面与自检都读同一份，避免各处自己 `optInt` 猜字段名。
 *
 * 字段含义按名字一眼能懂，这里只注容易误读的几个：
 *  · `maxPace` 是**配速上限对应的秒数更小**（跑得更快），所以判定是 `pace >= maxPace`；
 *  · `minPace` 是**下限**（跑得更慢），判定是 `pace <= minPace`；
 *  · `segmentStrideAvg` 单位是**厘米**（150 = 1.5 米）；
 *  · `suspendTime` 是毫秒（120000 = 2 分钟），暂停超过它会被判静止异常；
 *  · `forbiddenWiFi` 表示禁止在 WiFi 下跑（我们只提示，不阻断）。
 */
data class RunRules(
    val weekMinTimes: Int = 0,
    val weekMaxTimes: Int = 0,
    val singleMinDistance: Int = 0,
    val singleMaxDistance: Int = 0,
    val totalTimes: Int = 0,
    val totalDistance: Int = 0,
    val minFrequency: Int = 0,
    val maxFrequency: Int = 0,
    val dayMaxTimes: Int = 0,
    val dayMaxDistance: Int = 0,
    /** 配速下界（秒/公里，越小越快） */
    val maxPace: Int = 0,
    /** 配速上界（秒/公里，越大越慢） */
    val minPace: Int = 0,
    /** 静止判定阈值（毫秒） */
    val suspendTimeMs: Int = 0,
    val forbiddenWifi: Boolean = false,
    val clockModeList: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val morningTimeFragment: String = "",
    val timeFragment: String = "",
    val weekMaxDistance: Int = 0,
    val remark: String = "",
    /** 步幅判定均值（厘米） */
    val segmentStrideAvgCm: Int = 0,
    val segmentStrideExceptionNum: Int = 0,
    val swingAmplitudeThreshold: Int = 0,
    val gpsWhiteFlag: Boolean = false
) {
    /** 配速是否落在本学期区间内。任一边是 0 表示服务端没给，按放行处理。 */
    fun paceOk(secPerKm: Int): Boolean {
        if (maxPace > 0 && secPerKm < maxPace) return false
        if (minPace > 0 && secPerKm > minPace) return false
        return true
    }

    /** 单次里程是否达标。 */
    fun distanceOk(meters: Double): Boolean =
        (singleMinDistance <= 0 || meters >= singleMinDistance) &&
            (singleMaxDistance <= 0 || meters <= singleMaxDistance)

    /** 给界面看的两三行摘要（只说有值的）。 */
    fun summary(): String = buildList {
        if (singleMinDistance > 0) add("单次 ≥" + singleMinDistance + " 米")
        if (singleMaxDistance > 0) add("单次 ≤" + singleMaxDistance + " 米")
        if (maxPace > 0 || minPace > 0) add("配速 " + maxPace + "–" + minPace + " 秒/公里")
        if (dayMaxTimes > 0) add("每天 " + dayMaxTimes + " 次")
        if (weekMaxTimes > 0) add("每周 " + weekMaxTimes + " 次")
        if (totalTimes > 0) add("本学期 " + totalTimes + " 次")
        if (suspendTimeMs > 0) add("静止阈值 " + suspendTimeMs / 1000 + " 秒")
        if (segmentStrideAvgCm > 0) add("步幅均值 " + segmentStrideAvgCm + " 厘米")
        if (timeFragment.isNotBlank()) add("时段 " + timeFragment)
        if (startDate.isNotBlank() && endDate.isNotBlank()) add(startDate + "–" + endDate)
    }.joinToString("　·　")

    companion object {
        /** 从回包里的 `schoolDemandRule`（也可能是它的父对象）解析。解不出的字段用默认值。 */
        fun parse(root: JSONObject?): RunRules {
            if (root == null) return RunRules()
            val o = root.optJSONObject("schoolDemandRule") ?: root
            return RunRules(
                weekMinTimes = o.optInt("weekMinTimes", 0),
                weekMaxTimes = o.optInt("weekMaxTimes", 0),
                singleMinDistance = o.optInt("singleMinDistance", 0),
                singleMaxDistance = o.optInt("singleMaxDistance", 0),
                totalTimes = o.optInt("totalTimes", 0),
                totalDistance = o.optInt("totalDistance", 0),
                minFrequency = o.optInt("minFrequency", 0),
                maxFrequency = o.optInt("maxFrequency", 0),
                dayMaxTimes = o.optInt("dayMaxTimes", 0),
                dayMaxDistance = o.optInt("dayMaxDistance", 0),
                maxPace = o.optInt("maxPace", 0),
                minPace = o.optInt("minPace", 0),
                suspendTimeMs = o.optInt("suspendTime", 0),
                forbiddenWifi = o.optBoolean("forbiddenWiFi", false),
                clockModeList = o.optString("clockModeList"),
                startDate = o.optString("startDate"),
                endDate = o.optString("endDate"),
                morningTimeFragment = o.optString("morningTimeFragment"),
                timeFragment = o.optString("timeFragment"),
                weekMaxDistance = o.optInt("weekMaxDistance", 0),
                remark = o.optString("remark"),
                segmentStrideAvgCm = o.optInt("segmentStrideAvg", 0),
                segmentStrideExceptionNum = o.optInt("segmentStrideExceptionNum", 0),
                swingAmplitudeThreshold = o.optInt("swingAmplitudeThreshold", 0),
                gpsWhiteFlag = o.optBoolean("gpsWhiteFlag", false)
            )
        }
    }
}
