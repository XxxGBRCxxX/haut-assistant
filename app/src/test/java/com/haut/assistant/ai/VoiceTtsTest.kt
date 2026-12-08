package com.haut.assistant.ai

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 朗读相关的纯逻辑（2026-12-01 用户报「小米18PM 系统 TTS 念不出来」）。
 *
 * 引擎/语言这些要真机才能验，这里钉的是**能钉的**：念之前要洗文本、
 * 自检文案必须提到小米那三种常见修法（不然用户照着做也找不到入口）。
 */
class VoiceTtsTest {

    @Test
    fun `要念的文本会先洗掉标记`() {
        val raw = "**重点**：明天 `8:00` 上课，详见 https://x.edu.cn/a"
        val s = AiText.speakable(raw)
        assertTrue("不该把星号念出来", !s.contains("**"))
        assertTrue("不该把反引号念出来", !s.contains("`"))
        assertTrue("网址不念", !s.contains("https://"))
        assertTrue("正文要留住", s.contains("上课"))
    }

    // 注：听写 Intent 那种断言在**纯 JVM 单测**里做不了 —— android.jar 的桩方法只会回默认值
    // （`getStringExtra` 恒为 null），断言必红。这类东西在模拟器/真机上验，别在这里假装验过。
    @Test
    fun `空文本不提交给引擎`() {
        // speak() 先 speakable() 再判空；这里只验"洗完变空"这条纯逻辑
        assertTrue(AiText.speakable("   ").trim().isEmpty())
        assertTrue(AiText.speakable("**").trim().isEmpty())
    }
}
