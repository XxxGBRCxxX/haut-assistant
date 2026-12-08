package com.haut.assistant.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图书馆那几层「返回上级」的台阶（用户 m17354 第 3 项）。
 *
 * 这里钉的是**层级顺序**，不是界面：真机上按错一次的表现是「返回上级没反应」
 * 或者「一下退到底」，两种都只有把每层单独走一遍才看得出来。
 */
class LibNavTest {

    @Test
    fun `三个子页的下标顺序与界面一致`() {
        assertEquals(0, LibNav.SMART)
        assertEquals(1, LibNav.SEARCH)
        assertEquals(2, LibNav.BOOK)
    }

    @Test
    fun `在预约的我的上返回 退回预约本身而不是退出图书馆`() {
        val step = LibNav.back(LibNav.BOOK, mine = true, rooms = false)
        assertEquals(LibNav.BOOK, step.sub)
        assertFalse(step.mine)
        assertFalse(step.rooms)
        assertFalse(step.exit)
    }

    @Test
    fun `在预约的空间上返回 退回预约本身`() {
        val step = LibNav.back(LibNav.BOOK, mine = false, rooms = true)
        assertEquals(LibNav.BOOK, step.sub)
        assertFalse(step.mine)
        assertFalse(step.rooms)
        assertFalse(step.exit)
    }

    @Test
    fun `两层同时为真时先退我的那一层`() {
        val step = LibNav.back(LibNav.BOOK, mine = true, rooms = true)
        assertEquals(LibNav.BOOK, step.sub)
        assertFalse(step.mine)
        assertFalse(step.rooms)
        assertFalse(step.exit)
    }

    @Test
    fun `在预约的开头上返回 退到智能图书馆`() {
        val step = LibNav.back(LibNav.BOOK, mine = false, rooms = false)
        assertEquals(LibNav.SMART, step.sub)
        assertFalse(step.exit)
    }

    @Test
    fun `在图书检索上返回 退到智能图书馆`() {
        val step = LibNav.back(LibNav.SEARCH, mine = false, rooms = false)
        assertEquals(LibNav.SMART, step.sub)
        assertFalse(step.exit)
    }

    @Test
    fun `只有已经在智能图书馆上 才交给上一个一级标签`() {
        val step = LibNav.back(LibNav.SMART, mine = false, rooms = false)
        assertEquals(LibNav.SMART, step.sub)
        assertTrue(step.exit)
    }

    @Test
    fun `我的或空间的状态跑到智能图书馆上时 也按到顶处理`() {
        // 现实中这两层只可能在「预约」里开着；万一状态错位，也不该把人卡在图书馆里出不去
        val step = LibNav.back(LibNav.SMART, mine = true, rooms = true)
        assertEquals(LibNav.SMART, step.sub)
        assertFalse(step.mine)
        assertFalse(step.rooms)
        assertTrue(step.exit)
    }

    @Test
    fun `换子页时把预约里那两层收掉`() {
        val step = LibNav.openSub(LibNav.SEARCH)
        assertEquals(LibNav.SEARCH, step.sub)
        assertFalse(step.mine)
        assertFalse(step.rooms)
        assertFalse(step.exit)
    }

    @Test
    fun `换到预约时也停在预约开头`() {
        val step = LibNav.openSub(LibNav.BOOK)
        assertEquals(LibNav.BOOK, step.sub)
        assertFalse(step.mine)
        assertFalse(step.rooms)
    }

    @Test
    fun `子页下标越界当第一格处理`() {
        assertEquals(LibNav.SMART, LibNav.saneSub(-1))
        assertEquals(LibNav.SMART, LibNav.saneSub(5))
        assertEquals(LibNav.SMART, LibNav.saneSub(99))
        assertEquals(LibNav.SMART, LibNav.saneSub(0))
        assertEquals(LibNav.SEARCH, LibNav.saneSub(1))
        assertEquals(LibNav.BOOK, LibNav.saneSub(2))
        // 2026-10-15 起图书馆那一页是**底部五格**：3 = 预约助手、4 = 我的，
        // 两个都是合法的小标（原来只有 0..2，3 会被当成越界回落到第一格）。
        assertEquals(LibNav.ASSISTANT, LibNav.saneSub(3))
        assertEquals(LibNav.MINE, LibNav.saneSub(4))
    }
}
