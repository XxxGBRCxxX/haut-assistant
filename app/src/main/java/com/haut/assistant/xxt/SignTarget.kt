package com.haut.assistant.xxt

/**
 * 「这次签到该带哪套 courseId / classId」（**纯逻辑**，可单测）—— 2026-12-11 用户报的第二个问题：
 *
 * > 拉取课程后 取全部课程 点进去签到任务 不会带上课程id
 *
 * ## 病根
 * 签到页的课程 id 只从「当前选中的那门课」拿（`courses[courseIdx]`）。用户在
 * 「所有课程的签到」那张合并表里点一条时，`courseIdx` 往往还是 **-1（全部课程）**，
 * 于是 `courseId` 与 `classId` 都是空串 —— 这条签到发出去就没带课程，服务端记不上。
 *
 * ## 三档优先级（高到低）
 * 1. **点的那一行自己带的**（合并表里每条都记着它属于哪门课）—— 最可靠，
 *    因为它就是那条活动真实的课程，与当前 chip 选的是不是同一门无关；
 * 2. **用户在上方 chip 里选中的课**；
 * 3. 都没有 → 空串（**不猜**，宁可让界面提示「先选一门课」）。
 *
 * 为什么不「回退到第一门课」：那会把 A 课的签到记到 B 课名下，
 * 服务端要么拒、要么记错，比不带更糟。
 */
object SignTarget {

    /** 一套课程标识。空串 = 不知道。 */
    data class Ids(val courseId: String = "", val classId: String = "")

    /**
     * 挑一套 id。
     *
     * @param actCourseId 被点的那条活动自带的 courseId（没有就空串）
     * @param actClassId  同上，classId
     * @param pickedCourseId 上方 chip 选中的课（「全部课程」时为空）
     * @param pickedClassId  同上
     */
    fun of(
        actCourseId: String = "",
        actClassId: String = "",
        pickedCourseId: String = "",
        pickedClassId: String = ""
    ): Ids {
        val a = actCourseId.trim()
        val ac = actClassId.trim()
        // 一行里两个都在才算数：只有一个的话是残缺数据，不能半套用
        if (a.isNotEmpty() && ac.isNotEmpty()) return Ids(a, ac)
        val p = pickedCourseId.trim()
        val pc = pickedClassId.trim()
        if (p.isNotEmpty() && pc.isNotEmpty()) return Ids(p, pc)
        return Ids()
    }

    /** 缺 id 时给人看的一句话；齐了回空串（界面不用显示）。 */
    fun missingHint(ids: Ids): String =
        if (ids.courseId.isNotEmpty() && ids.classId.isNotEmpty()) ""
        else "这次签到还不知道属于哪门课：在上方选一门课，或从「所有课程的签到」里点一条带课程的活动"
}
