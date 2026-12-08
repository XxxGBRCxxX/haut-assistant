package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.39.0：修「AI 写文件写出一堆 `(invalid)`」。
 *
 * 根因是**名字里带 `/` 时被当成非法 → 空名字 → SAF 造 `(invalid)` 并返回成功**。
 * 这里钉住三件事：拆路径、判非法名、要不要改名。
 */
class WorkspacePathTest {

    @Test
    fun `名字里带斜杠就拆成目录加文件名`() {
        val t = WorkspacePath.normalize("", "cx-listening-helper/helper.js")
        assertEquals("cx-listening-helper", t.dir)
        assertEquals("helper.js", t.name)
        assertTrue(t.ok)
    }

    @Test
    fun `已有子目录时合并到里面`() {
        val t = WorkspacePath.normalize("scripts", "a/b/x.py")
        assertEquals("scripts/a/b", t.dir)
        assertEquals("x.py", t.name)
        assertEquals("scripts/x.py", WorkspacePath.normalize("scripts", "x.py").let { it.dir + "/" + it.name })
    }

    @Test
    fun `前导斜杠与反斜杠都当目录分隔`() {
        val t = WorkspacePath.normalize("", "/a\\\\b\\\\c.txt")
        assertEquals("a/b", t.dir)
        assertEquals("c.txt", t.name)
        assertTrue(WorkspacePath.normalize("", "a\\\\c.txt").let { it.dir == "a" && it.name == "c.txt" })
    }

    @Test
    fun `全是斜杠或空白就是非法名字`() {
        assertFalse(WorkspacePath.normalize("", "   ").ok)
        assertFalse(WorkspacePath.normalize("", "///").ok)
        assertFalse(WorkspacePath.normalize("", "").ok)
    }

    @Test
    fun `危险字符换成下划线，结尾的点去掉`() {
        assertEquals("a_b_c.txt", WorkspacePath.safeName("a:b?c.txt"))
        assertEquals("name", WorkspacePath.safeName("name..."))
        assertEquals("", WorkspacePath.safeName("..."))
    }

    @Test
    fun `系统兜底名要认出来`() {
        assertTrue(WorkspacePath.isInvalidName(null))
        assertTrue(WorkspacePath.isInvalidName(""))
        assertTrue(WorkspacePath.isInvalidName("(invalid)"))
        assertTrue(WorkspacePath.isInvalidName("(invalid) (1)"))
        assertFalse(WorkspacePath.isInvalidName("helper.js"))
        assertFalse(WorkspacePath.isInvalidName("我的笔记.txt"))
    }

    @Test
    fun `系统改了名才需要改名`() {
        assertTrue(WorkspacePath.needsRename("a.js", "a (1).js"))
        assertFalse(WorkspacePath.needsRename("a.js", "a.js"))
        assertFalse(WorkspacePath.needsRename("a.js", null))
        assertFalse("兜底名不走 rename，直接删", WorkspacePath.needsRename("a.js", "(invalid)"))
    }

    @Test
    fun `模型给整条路径也不会再落到空名字`() {
        // 这两个正是用户截图里 (invalid) 与 (invalid) (1) 的来源
        val js = WorkspacePath.normalize("", "cx-listening-helper/collect.js")
        val py = WorkspacePath.normalize("", "cx-listening-helper/collect.py")
        assertTrue(js.ok && py.ok)
        assertEquals("collect.js", js.name)
        assertEquals("collect.py", py.name)
    }
}
