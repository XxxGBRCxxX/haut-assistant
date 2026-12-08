package com.haut.assistant.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回答清洗（2026-12-01 算法优化：正则提成常量后，行为必须一字不差）。
 *
 * 这些用例同时钉住用户真踩过的两种洪水：**网页源码**、**CSS 声明**。
 */
class PlainAnswerTest {

    @Test
    fun `工具调用块被去掉，正文留住`() {
        val raw = "先看看工作区\n```tool\n{\"tool\":\"file.list\",\"args\":{}}\n```\n文件有 6 个"
        val t = AiText.plainAnswer(raw)
        assertFalse(t.contains("tool\""))
        assertTrue(t.contains("先看看工作区"))
        assertTrue(t.contains("文件有 6 个"))
    }

    @Test
    fun `网页源码被剪掉并说明`() {
        val raw = "结论：今天没有新课。\n<div style=\"font-family: 'Segoe UI'\"><span>a</span><p>b</p>"
        val t = AiText.plainAnswer(raw)
        assertTrue("正文要留住", t.contains("今天没有新课"))
        assertFalse("标签不许留", t.contains("<div"))
        assertTrue("要说明剪掉了什么", t.contains("网页源码已隐藏"))
    }

    @Test
    fun `CSS 行被去掉，正常句子不受影响`() {
        val raw = "color: #666;\nfont-size: 11px;\n明天第一节是高等数学。"
        val t = AiText.plainAnswer(raw)
        assertFalse(t.contains("font-size"))
        assertTrue(t.contains("明天第一节是高等数学"))
    }

    @Test
    fun `正常提到小于号不误伤`() {
        val t = AiText.plainAnswer("如果 a<b 就取 a；这是数学，不是标签。")
        assertTrue(t.contains("a<b"))
    }

    @Test
    fun `长回答也不会卡（1 万行）`() {
        val big = (1..10000).joinToString("\n") { "第 $it 行：**加粗** 与 `代码` 和 <b>标签</b>" }
        val t0 = System.currentTimeMillis()
        val t = AiText.plainAnswer(big)
        val ms = System.currentTimeMillis() - t0
        assertTrue("文字要在", t.contains("第 1 行"))
        assertFalse("星号要去掉", t.contains("**"))
        assertTrue("1 万行要在 2 秒内处理完（实测远小于此）", ms < 2000)
    }
}
