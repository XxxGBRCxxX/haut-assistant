package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 清理计划解析（2026-11-30）：认两种写法，看不懂的行要计数而不是默默丢。 */
class CleanPlanTest {

    @Test
    fun `删除与移动都能认`() {
        val p = CleanPlan.parse("删除: 旧笔记.txt\n报告.pdf -> 归档/\n图片.jpg => 相册/")
        assertEquals(3, p.items.size)
        assertEquals(CleanPlan.Item.Kind.DELETE, p.items[0].kind)
        assertEquals("旧笔记.txt", p.items[0].from)
        assertEquals(CleanPlan.Item.Kind.MOVE, p.items[1].kind)
        assertEquals("归档/", p.items[1].to)
        assertEquals("相册/", p.items[2].to)
    }

    @Test
    fun `删除的几种写法`() {
        assertEquals(1, CleanPlan.parse("删掉 a.txt").items.size)
        assertEquals(1, CleanPlan.parse("delete a.txt").items.size)
        assertEquals(1, CleanPlan.parse("- 删除：a.txt").items.size)
    }

    @Test
    fun `看不懂的行要计数`() {
        val p = CleanPlan.parse("这里是一段说明文字\n删除: a.txt")
        assertEquals(1, p.items.size)
        assertEquals(1, p.ignored)
    }

    @Test
    fun `空文本回空`() {
        val p = CleanPlan.parse("   \n\n")
        assertFalse(p.ok)
        assertEquals(0, p.ignored)
    }

    @Test
    fun `总结数清删与移`() {
        val p = CleanPlan.parse("删除: a\n删除: b\nc -> d/")
        val s = CleanPlan.summary(p)
        assertTrue(s, s.contains("计划 3 条"))
        assertTrue(s, s.contains("删 2 个"))
        assertTrue(s, s.contains("移 1 个"))
    }

    @Test
    fun `只说明白有没看懂的行`() {
        val p = CleanPlan.parse("随便一句话")
        assertTrue(CleanPlan.summary(p).contains("没看懂"))
    }

    /**
     * 2026-12-01 模拟器上真踩到：一句普通解释里有「在『工大 AI → 设置』里选一个目录」，
     * 界面于是冒出「计划 2 条：删 0 个、移 2 个」。箭头两边不像文件名就不许算移动。
     */
    @Test
    fun `解释文字里的箭头不算移动`() {
        val p = CleanPlan.parse(
            "请先到「工大 AI → 设置」里选一个目录作为工作区，选好后再跟我说一声，" +
                "我就把「你好」追加写入工作区根目录的 note.txt。"
        )
        assertEquals(0, p.items.size)
        // 真计划照旧能认
        val real = CleanPlan.parse("a.txt -> 归档/\nb.txt => 归档/")
        assertEquals(2, real.items.size)
    }

    @Test
    fun `条目文案`() {
        val d = CleanPlan.Item(CleanPlan.Item.Kind.DELETE, "a.txt")
        assertEquals("删除 a.txt", d.line())
        val m = CleanPlan.Item(CleanPlan.Item.Kind.MOVE, "a.txt", "b/")
        assertEquals("把 a.txt 移到 b/", m.line())
    }

    /**
     * 真机截图（2026-12-01）：「工作区有什么」这种提问，模型回的是一段**说明**：
     * ```
     * - 查某文件内容 → file.list {...}
     * - 查总占用 → file.du {...}
     * ```
     * 以前被当成「移动计划」弹出来要人确认（点下去真会动文件）。三道门要挡住它。
     */
    @Test
    fun `说明文字不会被当成整理计划`() {
        val answer = "- 查某文件内容 → file.list {...}\n- 查总占用 → file.du {...}"
        // ① 意图门：用户只是问「工作区有什么」
        assertTrue("不是整理意图就不解析", CleanPlan.parse(answer, "工作区有什么").items.isEmpty())
        // ② 名字门：就算没传问题，纯中文短语也不当文件名
        assertTrue(CleanPlan.parse(answer).items.isEmpty())
    }

    @Test
    fun `真正的整理计划照旧能解析`() {
        val answer = "- 123.mp3 -> 音频/\n- 6464.mp3 -> 音频/"
        val p = CleanPlan.parse(answer, "帮我把 mp3 都整理进 音频 文件夹")
        assertEquals(2, p.items.size)
        assertTrue(CleanPlan.looksLikeTidyIntent("帮我把 mp3 都整理进 音频 文件夹"))
        assertFalse(CleanPlan.looksLikeTidyIntent("工作区有什么"))
    }
}
