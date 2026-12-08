package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 输入条那颗圆按钮的语义（2026-12-03 用户图 2：打断与发送合并成一颗）。
 *
 * 这组断言钉的是一条产品承诺：**同一颗按钮，有字就发、没字就停**；
 * 有字且正在回答时，点它不是「排队等半天」，而是「打断上一轮、这句马上发」。
 */
class ComposerActionTest {


    @Test
    fun `空着也没在跑 就是暗的`() {
        assertEquals(ComposerAction.Kind.DISABLED, ComposerAction.of(busy = false, text = "", canSend = true))
        assertEquals(ComposerAction.Kind.DISABLED, ComposerAction.of(busy = false, text = "   ", canSend = true))
    }

    @Test
    fun `空着但在跑 就是停止`() {
        assertEquals(ComposerAction.Kind.STOP, ComposerAction.of(busy = true, text = "", canSend = false))
        assertEquals(ComposerAction.Kind.STOP, ComposerAction.of(busy = true, text = " \n ", canSend = true))
    }

    @Test
    fun `有字闲着 就是发送`() {
        assertEquals(ComposerAction.Kind.SEND, ComposerAction.of(busy = false, text = "你好", canSend = true))
    }

    @Test
    fun `有字还在跑 打断并发送`() {
        assertEquals(ComposerAction.Kind.INTERRUPT_SEND, ComposerAction.of(busy = true, text = "你好", canSend = true))
    }

    @Test
    fun `没票又不在本地快答 有字也发不出去`() {
        assertEquals(ComposerAction.Kind.DISABLED, ComposerAction.of(busy = false, text = "你好", canSend = false))
        // 没票但正在跑：仍然可以先停（停止不需要票）
        assertEquals(ComposerAction.Kind.STOP, ComposerAction.of(busy = true, text = "", canSend = false))
        // 没票 + 有字 + 正在跑：不许「打断完才发现发不出去」，所以直接禁用
        assertEquals(ComposerAction.Kind.DISABLED, ComposerAction.of(busy = true, text = "你好", canSend = false))
    }

    @Test
    fun `画什么与要不要先停`() {
        assertTrue(ComposerAction.isStop(ComposerAction.Kind.STOP))
        assertFalse(ComposerAction.isStop(ComposerAction.Kind.SEND))
        assertFalse(ComposerAction.isStop(ComposerAction.Kind.INTERRUPT_SEND))
        assertTrue(ComposerAction.stopsFirst(ComposerAction.Kind.STOP))
        assertTrue(ComposerAction.stopsFirst(ComposerAction.Kind.INTERRUPT_SEND))
        assertFalse(ComposerAction.stopsFirst(ComposerAction.Kind.SEND))
        assertFalse(ComposerAction.stopsFirst(ComposerAction.Kind.DISABLED))
    }
}
