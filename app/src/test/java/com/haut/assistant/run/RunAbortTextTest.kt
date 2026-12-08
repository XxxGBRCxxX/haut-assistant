package com.haut.assistant.run

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「结束未完成跑步失败」的文案（`run/RunAbortText.kt`）。
 *
 * 用户 2026-10-28 的截图里那段字有两个毛病：**同一件事说两遍**（两层文案叠加，结尾出现「。。」），
 * 以及**劝人去闪动 App 点「结束跑步」** —— 那条我们刚实测过，App 自己也是同一句失败。
 * 这里把这些约束钉成断言。
 */
class RunAbortTextTest {

    private val code = "26102818291598000"

    @Test
    fun `1112 场景说清是服务端自己出错，且不劝人再去闪动 App 点结束`() {
        val s = RunAbortText.describe(code, 1112, "网络可能异常，请稍后再试或联系客服", "您的手速太快了", true)
        assertTrue("没提到 1112：" + s, s.contains("1112"))
        assertTrue("没说清是服务端处理记录时出错", s.contains("自己出错"))
        assertTrue("没给下一步（过期/客服）", s.contains("过期") && s.contains("客服"))
        assertTrue("没提醒复查状态", s.contains("复查"))
        // 关键：不许再引导用户去 App 里点结束（已验证无效）
        assertFalse("还在劝人去闪动 App 点结束：" + s, s.contains("或者到闪动 App 里点"))
        assertTrue("应当明说 App 里也一样失败", s.contains("一样"))
    }

    @Test
    fun `1006 场景只让人等一会儿再来`() {
        val s = RunAbortText.describe(code, 1006, "您的手速太快了", "", true)
        assertTrue(s.contains("1006"))
        assertTrue("没让等一会儿", s.contains("二十秒"))
        assertFalse("1006 不该提过期", s.contains("过期"))
    }

    @Test
    fun `1002 场景承认可能是我们的问题`() {
        val s = RunAbortText.describe(code, 1002, "参数不合法", "", true)
        assertTrue(s.contains("1002"))
        assertTrue("没有承认可能是我们的错", s.contains("我们这边"))
    }

    @Test
    fun `文案里同一件事只说一遍（不出现重复的句号段）`() {
        val s = RunAbortText.describe(code, 1112, "网络可能异常", "您的手速太快了", true)
        assertFalse("出现了连续句号：" + s, s.contains("。。"))
        // 「过期」只应出现在「下一步」那一句里，不该两处重复劝
        val times = Regex("过期").findAll(s).count()
        assertTrue("「过期」出现了 " + times + " 次（应 ≤2：原因/下一步之一）", times <= 2)
    }

    @Test
    fun `服务端原话只引一次，过长会截断`() {
        val long = "网".repeat(200)
        val s = RunAbortText.describe(code, 1112, long, "", true)
        assertTrue("原话没有截断", s.length < 400)
        assertTrue("没有原话标签", s.contains("服务端原话"))
    }

    @Test
    fun `成功文案只报一句结论`() {
        val s = RunAbortText.describeOk(code)
        assertTrue(s.contains(code))
        assertTrue("应当说明复查已清空", s.contains("复查"))
    }

    @Test
    fun `码为 0（没拿到返回码）也不崩、也给下一步`() {
        val s = RunAbortText.describe(code, 0, "", "", true)
        assertTrue(s.contains(code))
        assertTrue("没有给下一步", s.contains("重试") || s.contains("发我"))
    }
}
