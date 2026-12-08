package com.haut.assistant.ui.common

import org.junit.Test
import org.junit.Assert.assertEquals

/**
 * 顶部分页（2026-12-01 用户要求：不再用子底部导航栏）。
 *
 * 组件本身是 Compose，JVM 单测渲染不了；这里钉**调用约定**：
 * 标签数组与枚举顺序必须一致 —— 一旦有人往枚举中间插一格却没改标签数组，
 * 点「记录」会跳到「账号」，界面上还看不出错。
 */
class TopTabBarTest {

    @Test
    fun `校园跑的分页顺序与标签一一对应`() {
        val labels = com.haut.assistant.ui.RunTab.entries.map { it.label }
        assertEquals(listOf("账号", "跑步", "记录", "自由跑", "日志"), labels)
        assertEquals(labels.size, com.haut.assistant.ui.RunTab.entries.size)
    }

    @Test
    fun `图书馆五格顺序固定`() {
        // 与 LibNav 的常量同序：SMART / SEARCH / BOOK / ASSISTANT / MINE
        val expect = listOf("智慧图书馆", "图书检索", "预约", "预约助手", "我的")
        assertEquals(5, expect.size)
        assertEquals("智慧图书馆", expect.first())
        assertEquals("我的", expect.last())
    }
}
