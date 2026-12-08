package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.98.0 新增的两块纯逻辑：
 * - 对话记录第 5 段「附件路径」的编解码与老数据兼容；
 * - `card.show` 的参数解析（路径去重、上限 8、空值忽略）。
 */
class AttachmentCardTest {

    @Test
    fun `附件路径能存能读`() {
        val list = listOf(
            ConvStore.Msg(
                "c1", "你", "看看这张", trace = "",
                files = "/data/x/ai_img/1_a.jpg\u0002/data/x/ai_img/2_b.png"
            )
        )
        val back = ConvStore.decode(ConvStore.encode(list)).first()
        assertEquals(2, back.files.split("\u0002").size)
        assertTrue(back.files.contains("1_a.jpg"))
    }

    @Test
    fun `老的三段与四段数据照旧能读`() {
        val three = ConvStore.decode("c1\u0001你\u0001你好")
        assertEquals(1, three.size)
        assertEquals("", three.first().trace)
        assertEquals("", three.first().files)
        val four = ConvStore.decode("c1\u0001AI\u0001答\u0001THINK|想")
        assertEquals("THINK|想", four.first().trace)
        assertEquals("", four.first().files)
    }

    @Test
    fun `附件里的反斜杠与换行不会撑坏一行`() {
        val p = "C:\\a\\b.jpg\u0002/x/换\n行.png"
        val back = ConvStore.decode(ConvStore.encode(listOf(ConvStore.Msg("c", "你", "t", "", p)))).first()
        assertEquals(p, back.files)
        assertEquals(1, ConvStore.decode(ConvStore.encode(listOf(ConvStore.Msg("c", "你", "t", "", p)))).size)
    }

    // ── card.show 参数 ─────────────────────────────────────────

    @Test
    fun `path 与 paths 都认且去重`() {
        val args = org.json.JSONObject()
            .put("path", "/a.png")
            .put("paths", org.json.JSONArray().put("/b.pdf").put("/a.png"))
        val out = AgentTools.cardPaths(args)
        assertEquals(listOf("/a.png", "/b.pdf"), out)
    }

    @Test
    fun `最多八张且忽略空串`() {
        val arr = org.json.JSONArray()
        for (i in 1..12) arr.put("/f$i.png")
        arr.put("")
        val out = AgentTools.cardPaths(org.json.JSONObject().put("paths", arr))
        assertEquals(8, out.size)
        assertFalse(out.any { it.isBlank() })
    }

    @Test
    fun `什么都没给时是空表`() {
        assertTrue(AgentTools.cardPaths(org.json.JSONObject()).isEmpty())
    }

    // ── Python 库 ──────────────────────────────────────────────

    @Test
    fun `haut 库导出关键函数`() {
        val p = PyLib.PRELUDE
        for (name in listOf("def arg(", "def say(", "def http_json(", "def read_text(", "def write_text(", "ARGS =")) {
            assertTrue("缺 $name", p.contains(name))
        }
    }

    @Test
    fun `内置 Python 模板都能当代码工具通过校验`() {
        assertTrue(PyLib.SAMPLES.size >= 4)
        for (s in PyLib.SAMPLES) {
            val p = ToolPlugin.Plugin(
                name = ToolPlugin.normalizeName(s.name),
                title = s.title,
                desc = s.desc,
                kind = ToolPlugin.Kind.CODE,
                body = s.code,
                write = false
            )
            assertEquals(s.name, "", ToolPlugin.validate(p))
            assertTrue(s.title.isNotBlank() && s.code.contains("from haut import"))
        }
    }
}
