package com.haut.assistant.data.repo

import com.haut.assistant.data.model.Grade

/**
 * **绩点目标反推**（2026-11-30）。
 *
 * ## 回答的问题
 * 「我想毕业时平均绩点 3.5，剩下的课平均要考多少？」
 *
 * ## 算式（学分加权）
 * ```
 * 目标 × (已修学分 + 剩余学分) = 已得学分绩点 + 剩余学分 × 需要平均绩点
 * ⇒ 需要平均绩点 = (目标 × 总学分 − 已得学分绩点) ÷ 剩余学分
 * ```
 * `已得学分绩点` = Σ(学分 × 绩点)，用的是**已出成绩**的那些课。
 *
 * ## 三条不糊弄
 * 1. **剩余学分要你给**：本机没有培养方案总学分，猜一个数字算出来的「需要 2.9」是假的；
 * 2. 算出来 **> 5.0** 就直说「不可能」——五分制封顶，别说「努力就有希望」；
 * 3. 算出来 **≤ 0** 就说「已经够了」——这时候还报一个负数绩点很荒谬。
 */
object GpaTarget {

    /** 五分制上限（本校绩点封顶）。 */
    const val MAX_GPA = 5.0

    /** 一次反推的结果。 */
    data class Need(
        /** 你想要的目标绩点。 */
        val target: Double,
        /** 已经出成绩的学分合计（只算能算出绩点的课）。 */
        val doneCredit: Double,
        /** 已得学分绩点（Σ 学分×绩点）。 */
        val earnedPoints: Double,
        /** 剩余学分（用户给的）。 */
        val remainCredit: Double,
        /** 剩余课程需要的平均绩点；算不出（或不需要）时为 null。 */
        val neededGpa: Double? = null,
        /** 已经达标（剩余课程哪怕全 0 也能到目标）。 */
        val alreadyEnough: Boolean = false,
        /** 不可能（需要 > 5.0）。 */
        val impossible: Boolean = false,
        /** 给用户看的一句话。 */
        val text: String = ""
    )

    /**
     * 反推。
     *
     * @param targetGpa 目标平均绩点（0..5）
     * @param grades 全部成绩
     * @param remainCredit 剩余学分；null 或 <= 0 表示用户还没填
     */
    fun compute(targetGpa: Double, grades: List<Grade>, remainCredit: Double?): Need {
        var credit = 0.0
        var points = 0.0
        for (g in grades) {
            if (g.exemptFromGpa) continue
            val c = creditOf(g) ?: continue
            val p = gpaOf(g) ?: continue
            credit += c
            points += c * p
        }
        if (credit <= 0.0) {
            return Need(targetGpa, 0.0, 0.0, remainCredit ?: 0.0,
                text = "还没有能算出绩点的成绩，反推不了。")
        }
        val remain = remainCredit ?: 0.0
        if (remain <= 0.0) {
            return Need(
                targetGpa, credit, points, remain,
                text = "先填「剩下还有多少学分」——本机没有培养方案，这个数只能你给。" +
                    "现在已修 " + one(credit) + " 学分，平均绩点 " + one(points / credit) + "。"
            )
        }
        val total = credit + remain
        val needed = (targetGpa * total - points) / remain
        return when {
            needed > MAX_GPA -> Need(
                targetGpa, credit, points, remain, neededGpa = needed, impossible = true,
                text = "按五分制算，剩下 " + one(remain) + " 学分平均要 " + one(needed) +
                    " 才够 " + one(targetGpa) + "——超过上限 5.0，这个目标已经不可能了。" +
                    "要么把目标降到 " + one((points + MAX_GPA * remain) / total) + " 以下，要么重修刷分。"
            )
            needed <= 0.0 -> Need(
                targetGpa, credit, points, remain, neededGpa = 0.0, alreadyEnough = true,
                text = "已经够了：剩下 " + one(remain) + " 学分就算全拿 0 分，平均绩点也不会掉到 " +
                    one(targetGpa) + " 以下。"
            )
            else -> Need(
                targetGpa, credit, points, remain, neededGpa = needed,
                text = "剩下 " + one(remain) + " 学分平均要 " + one(needed) + " 才够 " + one(targetGpa) +
                    "（已修 " + one(credit) + " 学分，已得学分绩点 " + one(points) + "）。"
            )
        }
    }

    /** 学分：认不出回 null（不拿 0 顶）。 */
    private fun creditOf(g: Grade): Double? =
        g.xf.trim().toDoubleOrNull()?.takeIf { it > 0.0 }

    /** 绩点：优先教务给的 `jd`，没有就用学分绩点反推。 */
    private fun gpaOf(g: Grade): Double? {
        g.jd.trim().toDoubleOrNull()?.let { if (it in 0.0..MAX_GPA) return it }
        val c = creditOf(g) ?: return null
        val xfjd = g.xfjd.trim().toDoubleOrNull() ?: return null
        if (xfjd < 0.0) return null
        return (xfjd / c).takeIf { it in 0.0..MAX_GPA }
    }

    /** 一位小数，整数不带小数点。 */
    private fun one(v: Double): String =
        if (Math.abs(v - Math.round(v).toDouble()) < 0.05) Math.round(v).toString()
        else String.format(java.util.Locale.US, "%.2f", v)
}
