package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.33.0 的第二部分：全代码排查出来的算法问题（每条都有「以前错在哪」）。
 */
class AuditFixTest {

    // ① ConvStore 转义：以前只换行、不转义反斜杠，`\n` 两个字会被读成真换行
    @Test
    fun `对话记录里反斜杠与换行都能原样存取`() {
        val text = "正则里写 \\n 是换行，写 \\\\n 才是反斜杠加 n；这里还有真换行：\n第二行"
        val list = listOf(ConvStore.Msg("c1", "你", text))
        val back = ConvStore.decode(ConvStore.encode(list))
        assertEquals(1, back.size)
        assertEquals(text, back[0].text)
    }

    @Test
    fun `文本里的分段符不会把一条消息拆成两段`() {
        val text = "前半\u0001后半"
        val back = ConvStore.decode(ConvStore.encode(listOf(ConvStore.Msg("c", "AI", text))))
        assertEquals(text, back[0].text)
        assertEquals("", back[0].trace)
    }

    @Test
    fun `老格式（没转义）仍然能读`() {
        val old = "c\u0001你\u0001第一行\\n第二行"
        val back = ConvStore.decode(old)
        assertEquals(1, back.size)
        assertEquals("第一行\n第二行", back[0].text)
    }

    @Test
    fun `导出 Markdown 不再二次解释反斜杠`() {
        val md = ChatMeta.toMarkdown("t", listOf(ConvStore.Msg("c", "你", "写 \\n 表示换行")))
        assertTrue(md.contains("写 \\n 表示换行"))
        assertFalse(md.contains("写 \n 表示换行"))
    }

    // ② 清理计划：看不懂的行远多于看懂的 → 判定为说明，不弹执行卡
    @Test
    fun `说明文字配两条像移动的行也不算计划`() {
        val answer = buildString {
            appendLine("- a.mp3 -> 音频/")
            appendLine("- b.mp3 -> 音频/")
            for (i in 0 until 12) appendLine("- 说明第 " + i + " 行：这里只是一段解释文字")
        }
        val p = CleanPlan.parse(answer, "帮我整理 mp3")
        assertEquals(2, p.items.size)
        assertTrue("比值门要判成说明", p.explanation)
        assertFalse("说明不该弹执行卡", p.ok)
    }

    @Test
    fun `正常计划不会被比值门误伤`() {
        val answer = buildString {
            for (i in 0 until 4) appendLine("- f" + i + ".mp3 -> 音频/")
            appendLine("- 说明：以上是全部")
        }
        val p = CleanPlan.parse(answer, "帮我整理 mp3")
        assertTrue(p.ok)
        assertFalse(p.explanation)
    }

    // ③ carryOf 的小上限：以前 takeLast(负) 会抛
    @Test
    fun `工具结果上限很小时也不崩`() {
        val out = AgentLoop.carryOf("aaaa", "bbbb", max = 3)
        assertTrue(out.startsWith(AgentLoop.OMITTED_HINT))
        val out2 = AgentLoop.carryOf("x", "y", max = 0)
        assertEquals(AgentLoop.OMITTED_HINT, out2)
    }

    // ④ 错误事件：给人看的是 message，不是整串 JSON
    @Test
    fun `错误事件挑出 message`() {
        val raw = "{\"code\":\"invalid_param\",\"message\":\"Invalid upload file id\",\"status\":400}"
        assertEquals("Invalid upload file id", AiText.errorMessageOf(raw))
        assertEquals("纯文本错误", AiText.errorMessageOf("纯文本错误"))
        assertEquals("嵌套错误", AiText.errorMessageOf("{\"data\":{\"message\":\"嵌套错误\"}}"))
    }

    // ⑤ 多文件：不同动作混在一起也能过校验
    @Test
    fun `多文件计划能装下创建改删移四种动作`() {
        val ops = org.json.JSONArray()
        fun one(vararg kv: Pair<String, Any>) = org.json.JSONObject().apply { for ((k, v) in kv) put(k, v) }
        ops.put(one("op" to "create", "path" to "a.txt"))
        ops.put(one("op" to "edit", "path" to "a.txt", "find" to "x", "replace" to "y"))
        ops.put(one("op" to "copy", "path" to "a.txt", "to" to "b.txt"))
        ops.put(one("op" to "delete", "path" to "b.txt"))
        val items = MultiFilePlan.parse(ops)
        assertEquals(4, items.size)
        assertTrue(items.all { it.action != null })
    }
}
