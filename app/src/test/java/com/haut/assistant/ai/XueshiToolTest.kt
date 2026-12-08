package com.haut.assistant.ai

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学时"粘贴活动通知"的口径（2026-12-01 用户要求）。
 *
 * 工具本体要 android（XsStore 落盘），这里钉它依赖的**解析约定**：
 * 活动名要能从通知里捞出来、学时要能认出来、认不准就**不许入库**。
 */
class XueshiToolTest {

    @Test
    fun `通知里能捞出活动名与学时`() {
        val text = "关于开展「党员之家秋发展大会」活动的通知：本次活动计 2 学时，请各位参加。"
        val v = com.haut.assistant.xueshi.XsClassify.classify(text)
        val hours = v.hintHours ?: com.haut.assistant.xueshi.XsClassify.hoursOf(text)
        assertTrue("要能认出学时：$hours", hours != null && hours > 0)
        assertTrue("要能认出活动名：${v.title}", v.title.isNotBlank() || com.haut.assistant.xueshi.XsClassify.titleOf(text).isNotBlank())
    }

    @Test
    fun `学时后缀写法也认`() {
        val (title, h) = com.haut.assistant.xueshi.XsImport.parseActivity("团日活动七一讲话1.5学时")
        assertTrue(title.contains("团日活动"))
        assertTrue(h == 1.5)
    }

    @Test
    fun `没有学时就不该入库`() {
        // 这条是行为契约：解析不出学时 → 工具回"没有入库"，让人补
        val text = "通知：明天下午三点开会。"
        val hours = com.haut.assistant.xueshi.XsClassify.classify(text).hintHours
        assertTrue("不该瞎给一个学时", hours == null || hours <= 0.0)
    }
}
