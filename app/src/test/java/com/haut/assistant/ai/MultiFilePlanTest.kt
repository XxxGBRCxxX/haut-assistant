package com.haut.assistant.ai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.33.0：一次改多个文件（file.multi 的解析、校验、替换与并行判据）。 */
class MultiFilePlanTest {

    private fun ops(vararg objs: JSONObject): JSONArray = JSONArray().apply { objs.forEach { put(it) } }

    private fun op(vararg kv: Pair<String, Any>): JSONObject = JSONObject().apply {
        for ((k, v) in kv) put(k, v)
    }

    @Test
    fun `动作别名都认`() {
        assertEquals(MultiFilePlan.Op.CREATE, MultiFilePlan.opOf("新建"))
        assertEquals(MultiFilePlan.Op.WRITE, MultiFilePlan.opOf("write"))
        assertEquals(MultiFilePlan.Op.APPEND, MultiFilePlan.opOf("追加"))
        assertEquals(MultiFilePlan.Op.EDIT, MultiFilePlan.opOf("替换"))
        assertEquals(MultiFilePlan.Op.DELETE, MultiFilePlan.opOf("rm"))
        assertEquals(MultiFilePlan.Op.MOVE, MultiFilePlan.opOf("改名"))
        assertEquals(MultiFilePlan.Op.COPY, MultiFilePlan.opOf("cp"))
        assertEquals(MultiFilePlan.Op.MKDIR, MultiFilePlan.opOf("新建文件夹"))
        assertNull(MultiFilePlan.opOf("rm -rf"))
    }

    @Test
    fun `路径拆成目录与文件名`() {
        assertEquals("a/b" to "c.txt", MultiFilePlan.split("a/b/c.txt"))
        assertEquals("" to "c.txt", MultiFilePlan.split("/c.txt"))
        assertEquals("a" to "c.txt", MultiFilePlan.split("a\\c.txt"))
        assertEquals("" to "", MultiFilePlan.split("   "))
        assertEquals("" to "a_b.txt", MultiFilePlan.split("a:b.txt"))
    }

    @Test
    fun `一次解析多种动作`() {
        val items = MultiFilePlan.parse(
            ops(
                op("op" to "write", "path" to "a/1.txt", "text" to "hi"),
                op("op" to "edit", "path" to "a/2.txt", "find" to "TODO", "replace" to "DONE"),
                op("op" to "delete", "path" to "a/tmp.txt"),
                op("op" to "move", "from" to "a/1.txt", "to" to "b/1.txt")
            )
        )
        assertEquals(4, items.size)
        assertTrue(items.all { it.action != null })
        assertEquals(MultiFilePlan.Op.EDIT, items[1].action!!.op)
        assertEquals("TODO", items[1].action!!.find)
        assertEquals("b", items[3].action!!.toDir)
        assertEquals("1.txt", items[3].action!!.toName)
        assertNull(MultiFilePlan.validate(items))
    }

    @Test
    fun `坏条目只坏自己，不连累别人`() {
        val items = MultiFilePlan.parse(
            ops(
                op("op" to "fly", "path" to "a.txt"),
                op("op" to "edit", "path" to "b.txt"),
                op("op" to "delete")
            )
        )
        assertEquals(3, items.size)
        assertNull(items[0].action)
        assertTrue(items[0].error.contains("不认识"))
        assertTrue(items[1].error.contains("find"))
        assertTrue(items[2].error.contains("path"))
        // 全坏才整批拒绝
        assertNotNull(MultiFilePlan.validate(items))
    }

    @Test
    fun `超过 50 条就截断并说明`() {
        val arr = JSONArray()
        for (i in 0 until 60) arr.put(op("op" to "delete", "path" to "f" + i + ".txt"))
        val items = MultiFilePlan.parse(arr)
        assertEquals(MultiFilePlan.MAX_OPS + 1, items.size)
        assertTrue(items.last().error.contains("最多"))
    }

    @Test
    fun `替换全量、只换第一处、找不到不写回`() {
        val all = MultiFilePlan.applyEdit("TODO a TODO", "TODO", "DONE", false, true)!!
        assertEquals("DONE a DONE", all.first)
        assertEquals(2, all.second)
        val first = MultiFilePlan.applyEdit("TODO a TODO", "TODO", "DONE", false, false)!!
        assertEquals("DONE a TODO", first.first)
        assertEquals(1, first.second)
        assertNull(MultiFilePlan.applyEdit("没有这个词", "TODO", "DONE", false, true))
    }

    @Test
    fun `正则替换与错正则`() {
        val r = MultiFilePlan.applyEdit("a1 b2", "[a-z](\\d)", "X\$1", true, true)!!
        assertEquals("X1 X2", r.first)
        var thrown = false
        try {
            MultiFilePlan.applyEdit("x", "([", "y", true, true)
        } catch (e: Exception) {
            thrown = true
        }
        assertTrue("错正则要抛出来，让调用方说清楚", thrown)
    }

    @Test
    fun `计数与替换口径一致（不重叠）`() {
        assertEquals(1, MultiFilePlan.countOf("aaa", "aa"))
        assertEquals(2, MultiFilePlan.countOf("aaaa", "aa"))
    }

    @Test
    fun `预览行把动作与目标说清`() {
        val items = MultiFilePlan.parse(
            ops(
                op("op" to "edit", "path" to "a.txt", "find" to "x", "replace" to "y"),
                op("op" to "write", "path" to "b.txt", "text" to "hello")
            )
        )
        val l1 = MultiFilePlan.previewLine(items[0])
        assertTrue(l1.contains("改内容"))
        assertTrue(l1.contains("找「x」"))
        assertTrue(MultiFilePlan.previewLine(items[1]).contains("5 字"))
    }

    @Test
    fun `总结里有成功与失败两条数`() {
        val s = MultiFilePlan.summary(
            listOf(
                MultiFilePlan.Outcome(1, true, "1. ✓ 已写入 a.txt"),
                MultiFilePlan.Outcome(2, false, "2. ✗ 读不到 b.txt")
            )
        )
        assertTrue(s.contains("成功 1"))
        assertTrue(s.contains("失败 1"))
        assertTrue(s.contains("读不到 b.txt"))
    }

    @Test
    fun `并行只在根目录或绝对路径时允许`() {
        val root = MultiFilePlan.Action(MultiFilePlan.Op.WRITE, "", "a.txt", text = "x")
        val root2 = MultiFilePlan.Action(MultiFilePlan.Op.WRITE, "", "b.txt", text = "y")
        assertTrue(MultiFilePlan.canRunParallel(listOf(root, root2)))
        val sub = MultiFilePlan.Action(MultiFilePlan.Op.WRITE, "sub", "a.txt", text = "x")
        assertTrue(!MultiFilePlan.canRunParallel(listOf(root, sub)))
        val mk = MultiFilePlan.Action(MultiFilePlan.Op.MKDIR, "", "d")
        assertTrue(!MultiFilePlan.canRunParallel(listOf(mk, root)))
        assertTrue(!MultiFilePlan.canRunParallel(listOf(root)))
    }

    @Test
    fun `绝对路径靠开头斜杠自动认出`() {
        val items = MultiFilePlan.parse(ops(op("op" to "write", "path" to "/sdcard/a.txt", "text" to "x")))
        assertTrue(items[0].action!!.abs)
    }
}
