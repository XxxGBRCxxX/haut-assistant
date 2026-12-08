package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 解压落点（2026-12-01 用户报：`xx.zip` 解出来变成 `xx_A.png`，应该放进 `xx/`）。
 */
class ZipPlanTest {

    @Test
    fun `文件夹名从压缩包名来`() {
        assertEquals("素材", ZipPlan.folderNameOf("素材.zip"))
        assertEquals("素材", ZipPlan.folderNameOf("/sdcard/Download/素材.ZIP"))
        assertEquals("2026-素材合集", ZipPlan.folderNameOf("2026-素材合集.zip"))
        assertEquals("解压", ZipPlan.folderNameOf("!!!.zip"))
    }

    @Test
    fun `条目保留层级而不是压成下划线`() {
        assertEquals(listOf("a", "b", "c.png"), ZipPlan.entryPathOf("a/b/c.png"))
        assertEquals(listOf("c.png"), ZipPlan.entryPathOf("c.png"))
        assertEquals(listOf("素材", "图", "1.jpg"), ZipPlan.entryPathOf("素材/图/1.jpg"))
    }

    @Test
    fun `危险条目一律丢掉`() {
        assertTrue(ZipPlan.entryPathOf("../etc/passwd").isEmpty())
        assertTrue(ZipPlan.entryPathOf("/etc/passwd").isEmpty())
        assertTrue(ZipPlan.entryPathOf("   ").isEmpty())
    }

    @Test
    fun `目录条目与摘要文案`() {
        assertTrue(ZipPlan.isDirEntry("a/b/"))
        assertEquals(false, ZipPlan.isDirEntry("a/b.png"))
        val s = ZipPlan.summary("素材.zip", 12, 3)
        assertTrue(s.contains("素材/"))
        assertTrue(s.contains("12 个文件"))
    }
}
