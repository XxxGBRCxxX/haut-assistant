package com.haut.assistant.ai

import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.65.0：读屏播报文案（F7）。 */
class A11yTextTest {

    @Test
    fun `气泡说清是谁说的`() {
        assertTrue(A11yText.bubble("你", "帮我查签到").startsWith("我说："))
        assertTrue(A11yText.bubble("AI", "已经查到了").startsWith("AI 回答："))
    }

    @Test
    fun `长回答截断并提示后面还有`() {
        val long = "字".repeat(1000)
        val s = A11yText.bubble("AI", long)
        assertTrue(s.contains("后面还有"))
        assertTrue(s.length < 400)
    }

    @Test
    fun `有步骤时提示共几步`() {
        val s = A11yText.bubble("AI", "好了", 3)
        assertTrue(s.contains("共 3 步"))
        assertTrue(s.contains("展开"))
    }

    @Test
    fun `步骤压成一段并限制条数`() {
        val lines = (1..20).map { "第 " + it + " 步" }
        val s = A11yText.steps(lines)
        assertTrue(s.startsWith("执行步骤："))
        assertTrue(s.contains("第 8 步"))
        assertTrue(!s.contains("第 9 步"))
        assertTrue(s.contains("还有 12 条"))
    }

    @Test
    fun `没有步骤也不空白`() {
        assertTrue(A11yText.steps(emptyList()).contains("没有"))
    }
}
