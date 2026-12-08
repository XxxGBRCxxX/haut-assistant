package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.50.0：按轮折叠（F4）与提示词预设（E7 轻量）。 */
class Wave7Test {

    private val who = listOf("你", "AI", "你", "AI", "你", "AI", "你", "AI")

    @Test
    fun `保留两轮从倒数第二个你开始`() {
        // 四个「你」在下标 0/2/4/6；保留 2 轮 → 从 4 开始
        assertEquals(4, TurnFold.cutIndex(who, 2))
        assertEquals(4 until 8, TurnFold.visible(who, 2))
    }

    @Test
    fun `不够两轮就全显示`() {
        assertEquals(0, TurnFold.cutIndex(listOf("你", "AI"), 2))
        assertNull(TurnFold.visible(listOf("你", "AI"), 2))
        assertEquals(0, TurnFold.cutIndex(emptyList(), 2))
    }

    @Test
    fun `只看一轮也行`() {
        assertEquals(6, TurnFold.cutIndex(who, 1))
        // keep=0 等于全折叠（返回长度）
        assertEquals(8, TurnFold.cutIndex(who, 0))
    }

    @Test
    fun `预设往返与同名覆盖`() {
        var list = emptyList<PromptPresetPlan.Preset>()
        list = PromptPresetPlan.upsert(list, PromptPresetPlan.Preset("简洁", "只答要点"))
        list = PromptPresetPlan.upsert(list, PromptPresetPlan.Preset("简洁", "更短"))
        assertEquals(1, list.size)
        val back = PromptPresetPlan.decode(PromptPresetPlan.encode(list))
        assertEquals("更短", back[0].text)
    }

    @Test
    fun `预设按名字找，大小写不敏感`() {
        val list = listOf(PromptPresetPlan.Preset("Brief", "x"))
        assertEquals("Brief", PromptPresetPlan.find(list, "brief")?.name)
        assertNull(PromptPresetPlan.find(list, "nope"))
    }

    @Test
    fun `预设一行标出启用中`() {
        val p = PromptPresetPlan.Preset("简洁", "只答要点")
        assertTrue(PromptPresetPlan.line(p, true).contains("启用中"))
        assertTrue(!PromptPresetPlan.line(p, false).contains("启用中"))
    }
}
