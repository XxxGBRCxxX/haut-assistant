package com.haut.assistant.data.repo

import com.haut.assistant.data.model.Grade

/**
 * **把「同一门课的多条成绩」合成一条**（2026-12-14）。
 *
 * ## 为什么需要它
 * 教务的成绩表是「考试记录」而不是「课程列表」：一门课重修过一次就会回来两行
 * （初修 55 分、重修 90 分），补考、刷分同理。如果直接逐行累加，会出现三个错：
 *
 * 1. **学分被算两遍**：总学分虚高，毕业学分进度看起来比实际多；
 * 2. **平均绩点被低分拖住**：按「取最好一次」的通行口径，重修刷上去的分应该算数；
 * 3. **挂科数多算**：一门课挂过又重修过了，仍然被数成「1 门挂科」。
 *
 * ## 合并规则（三条，都可核对）
 * - **只按课程代码 [Grade.kch] 合并**。代码是空的就**不合并**：同名不同课（比如两个学期的
 *   「大学英语」）合并起来会把不相干的课揉成一门，比不合并更糟。
 * - 一组里**留「最好的一次」**：能算出绩点的优先于算不出的；都有绩点就比绩点，
 *   绩点一样比成绩，还一样就比学年学期（**留更晚的**，重修刷分取新）。
 * - **缓考 / 免修不参与挑选**：它们本来不计入绩点（判据在 `Grade.exemptFromGpa`），
 *   只有在整组都缓免时才留一条，避免这门课从统计里凭空消失。
 *
 * 本对象是**纯函数**：不改入参顺序、不读外部状态，同输入永远同输出。
 */
object GradeMerge {

    /**
     * 合并结果。
     *
     * @param list 合并后的成绩（保持原顺序里「每组第一次出现」的位置）
     * @param groups 被合并过的课程组数（0 表示没有重复记录）
     * @param dropped 被丢掉的行数
     */
    data class Merged(
        val list: List<Grade>,
        val groups: Int,
        val dropped: Int
    ) {
        val merged: Boolean get() = groups > 0

        /** 拼进「口径说明」的那半句；没合并过是空串（界面不许多说一句废话）。 */
        val note: String
            get() = if (!merged) "" else "；同一门课有 $dropped 条重复记录（重修 / 补考），按最好的一次合并"
    }

    fun byBest(grades: List<Grade>): Merged {
        if (grades.size < 2) return Merged(grades, 0, 0)

        val out = ArrayList<Grade>(grades.size)
        // 课程代码 → 在 out 里的下标；用 LinkedHashMap 保住「先出现的那门课先排」的顺序
        val seat = LinkedHashMap<String, Int>()
        var dropped = 0

        for (g in grades) {
            val key = g.kch.trim()
            if (key.isEmpty()) {
                // 认不出是哪门课：原样保留，绝不猜
                out.add(g)
                continue
            }
            val at = seat[key]
            if (at == null) {
                seat[key] = out.size
                out.add(g)
                continue
            }
            // 同一门课的第二条起：留更好的那条，位置不动
            val old = out[at]
            if (better(g, old)) out[at] = g
            dropped++
        }

        // 被合并过的「课程组」数：出现过两次以上的课程代码有几个
        val seen = HashSet<String>()
        val twice = HashSet<String>()
        for (g in grades) {
            val k = g.kch.trim()
            if (k.isEmpty()) continue
            if (!seen.add(k)) twice.add(k)
        }
        return Merged(out, twice.size, dropped)
    }

    /** [a] 是不是比 [b] 更适合代表这门课。 */
    private fun better(a: Grade, b: Grade): Boolean {
        // 缓考 / 免修：只要有一条能算绩点，就留能算的那条
        if (a.exemptFromGpa != b.exemptFromGpa) return b.exemptFromGpa

        val ga = gpaOf(a)
        val gb = gpaOf(b)
        if (ga != null && gb != null) {
            if (ga != gb) return ga > gb
        } else if (ga != null) {
            return true
        } else if (gb != null) {
            return false
        }

        val sa = a.score
        val sb = b.score
        if (sa != null && sb != null) {
            if (sa != sb) return sa > sb
        } else if (sa != null) {
            return true
        } else if (sb != null) {
            return false
        }
        if (a.failed != b.failed) return !a.failed

        // 成绩一样：留更晚的那一次（学年学期都可能是 "1" / "2026-2027" 这种字符串，
        // 逐位比较对「同格式」够用；认不出就保持先出现的）
        return termOf(a) > termOf(b)
    }

    /** 这门课的绩点：优先教务给的 `jd`，没有就用学分绩点反推；都没有回 null。 */
    private fun gpaOf(g: Grade): Double? {
        GpaStat.jwOf(g.jd)?.let { return it }
        val c = GpaStat.creditOf(g)
        if (c <= 0.0) return null
        val xfjd = g.xfjd.trim().toDoubleOrNull() ?: return null
        if (xfjd < 0.0) return null
        return (xfjd / c).takeIf { it in 0.0..GpaTarget.MAX_GPA }
    }

    private fun termOf(g: Grade): String = g.xnm.trim() + "-" + g.xqm.trim()
}
