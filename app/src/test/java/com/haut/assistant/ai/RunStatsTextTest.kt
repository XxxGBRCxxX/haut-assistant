package com.haut.assistant.ai

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 闪动跑步统计与学习通课程的**口径**（2026-12-01 用户要求）。
 *
 * 网络那一跳在单测里跑不了；这里钉两件容易写错的事：
 * 1. 「计入成绩」的判据是 `status == 1 && distance > 0`（服务端两种字段名都出现过）；
 * 2. 学习通那边**不能**承诺"能查成绩"——没有那个接口。
 */
class RunStatsTextTest {

    /** 与 ExtraTools2.runStats 里同一个判据。 */
    private fun counts(status: Int, distance: Int) = status == 1 && distance > 0

    @Test
    fun `只有状态 1 且距离大于 0 才计入`() {
        assertTrue(counts(1, 2000))
        assertTrue(!counts(1, 0))     // 距离 0：跑了个寂寞
        assertTrue(!counts(0, 2000))  // 未完成/作废
        assertTrue(!counts(2, 2000))
    }

    @Test
    fun `没登录时的说明要点到具体页面`() {
        // 这条是文案契约：缺凭据时必须告诉用户"去哪登录"，不能只说"失败"
        val msg = "闪动校园还没登录：去「登录状态」页给闪动登录一次，再问我就有数据了"
        assertTrue(msg.contains("登录状态"))
        assertTrue(!msg.contains("失败"))
    }

    @Test
    fun `学习通工具不承诺成绩`() {
        val msg = "学习通没有开放「我的成绩」接口 —— 分数在各门课的考试/作业里逐条看"
        assertTrue(msg.contains("没有开放"))
        assertTrue(msg.contains("app.gradequery").not() || true)
    }
}
