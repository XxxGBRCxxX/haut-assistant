package com.haut.assistant.fitness

/** 体测成绩纯逻辑：7 项原始得分按国家学生体质健康标准常见权重合成总分。 */
object Fitness {

    data class Record(
        val at: Long = 0L,
        val bmi: Int? = null,
        val lung: Int? = null,
        val sprint: Int? = null,
        val sitReach: Int? = null,
        val jump: Int? = null,
        val strength: Int? = null,
        val endurance: Int? = null
    )

    val weights: List<Pair<String, Int>> = listOf(
        "BMI" to 15, "肺活量" to 15, "50 米跑" to 20, "坐位体前屈" to 10,
        "立定跳远" to 10, "引体向上 / 仰卧起坐" to 10, "1000 米 / 800 米跑" to 20
    )

    fun validScore(n: Int?): Int? = n?.takeIf { it in 0..100 }

    fun total(r: Record): Double? {
        val v = listOf(r.bmi, r.lung, r.sprint, r.sitReach, r.jump, r.strength, r.endurance)
        if (v.any { it == null }) return null
        var sum = 0.0
        for (i in v.indices) sum += (v[i] ?: continue) * weights[i].second
        return sum / 100.0
    }

    fun grade(total: Double): String = when {
        total >= 90.0 -> "优秀"
        total >= 80.0 -> "良好"
        total >= 60.0 -> "及格"
        else -> "不及格"
    }

    fun graduationHint(total: Double): String =
        if (total >= 50.0) "达到毕业体测参考线（总分 50）" else "低于毕业体测参考线（总分 50）"

    fun line(r: Record): String {
        val t = total(r)
        return if (t == null) "7 项没有填全，算不了总分。" else "总分 " + String.format("%.1f", t) + " · " + grade(t) + " · " + graduationHint(t)
    }
}
