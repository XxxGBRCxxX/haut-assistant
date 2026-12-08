package com.haut.assistant.ai

/**
 * **传感器读数的文案与统计**（2026-12-02）。
 *
 * 纯逻辑：把「一串三轴采样」算成给人看的一句话，不在里面碰 Android。
 * 工具层负责注册监听、收样本，然后把样本数组交给这里。
 */
object SensorText {

    /** 支持的别名（用户说「重力」「指南针」都要认）。 */
    private val ALIASES = listOf(
        "accel" to listOf("加速度", "重力", "accel", "accelerometer", "重力感应"),
        "gyro" to listOf("陀螺", "gyro", "gyroscope", "旋转"),
        "light" to listOf("光", "light", "照度", "亮度"),
        "proximity" to listOf("距离", "proximity", "接近", "遮挡"),
        "magnetic" to listOf("磁场", "指南针", "magnetic", "compass", "罗盘"),
        "step" to listOf("步数", "计步", "step", "pedometer"),
        "pressure" to listOf("气压", "pressure", "海拔"),
        "humidity" to listOf("湿度", "humidity"),
        "temperature" to listOf("温度", "temperature"),
        "gravity" to listOf("重力向量", "gravity")
    )

    fun canonical(raw: String): String? {
        val q = raw.trim().lowercase()
        if (q.isEmpty()) return null
        for ((key, words) in ALIASES) {
            if (words.any { q == it.lowercase() || q.contains(it.lowercase()) }) return key
        }
        return null
    }

    /** 三轴样本的均值与极值：`x 0.21（-0.03~0.51） …`。 */
    fun axisStats(samples: List<FloatArray>, labels: List<String> = listOf("x", "y", "z")): String {
        if (samples.isEmpty()) return "没有采样"
        val n = samples.first().size
        val sb = StringBuilder()
        for (i in 0 until n) {
            val vals = samples.mapNotNull { it.getOrNull(i) }
            if (vals.isEmpty()) continue
            val avg = vals.average()
            if (i > 0) sb.append("　")
            sb.append(labels.getOrElse(i) { "v" + i }).append(" ")
                .append(String.format(java.util.Locale.US, "%.2f", avg))
            if (vals.size > 1) {
                sb.append("（").append(String.format(java.util.Locale.US, "%.2f", vals.min()))
                    .append("~").append(String.format(java.util.Locale.US, "%.2f", vals.max())).append("）")
            }
        }
        return sb.toString()
    }

    /** 单值样本（光/距离/气压）的平均：`平均 312.4（最小 12，最大 980）`。 */
    fun scalarStats(samples: List<Float>): String {
        if (samples.isEmpty()) return "没有采样"
        val avg = samples.average()
        val min = samples.min()
        val max = samples.max()
        return "平均 " + String.format(java.util.Locale.US, "%.1f", avg) +
            "（最小 " + String.format(java.util.Locale.US, "%.1f", min) +
            "，最大 " + String.format(java.util.Locale.US, "%.1f", max) + "）"
    }

    /** 把加速度换成「平放/竖握」这种一眼能懂的话；认不出就不说。 */
    fun postureOf(accel: FloatArray?): String {
        val a = accel ?: return ""
        if (a.size < 3) return ""
        val x = a[0]
        val y = a[1]
        val z = a[2]
        val g = kotlin.math.sqrt((x * x + y * y + z * z).toDouble()).toFloat()
        if (g < 4f) return "几乎没重力读数（可能没这颗传感器）"
        return when {
            z > 7f && kotlin.math.abs(x) < 3f && kotlin.math.abs(y) < 3f -> "平放（屏幕朝上）"
            z < -7f -> "屏幕朝下"
            y > 7f -> "竖着（顶部朝上）"
            y < -7f -> "竖着（顶部朝下）"
            else -> "倾斜着"
        }
    }
}
