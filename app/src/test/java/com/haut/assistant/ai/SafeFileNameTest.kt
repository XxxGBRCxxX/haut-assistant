package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 上传文件名消毒（2026-12-01 真机 debug 包：`HTTP 400 invalid_param / Filename contains invalid characters`）。
 *
 * 根因：文件名用了 SAF 的 `Uri.lastPathSegment`，里面有冒号（`primary:Download/a.png`）。
 */
class SafeFileNameTest {

    @Test
    fun `SAF 的冒号名会被洗掉`() {
        val n = AiText.safeFileName("primary:Download/hautws/请求.txt")
        assertFalse("不许再有冒号", n.contains(":"))
        assertTrue("要保住扩展名", n.endsWith(".txt"))
        assertTrue(n.contains("请求"))
    }

    @Test
    fun `纯 ID 名也能救回来`() {
        val n = AiText.safeFileName("image:1234")
        assertFalse(n.contains(":"))
        assertTrue("没有扩展名就补一个", n.contains("."))
        val n2 = AiText.safeFileName("msf:1000")
        assertFalse(n2.contains(":"))
    }

    @Test
    fun `空名字与超长名字都有人话兜底`() {
        assertTrue(AiText.safeFileName("").startsWith("upload-"))
        assertTrue(AiText.safeFileName("   ").startsWith("upload-"))
        val long = "很长的名字".repeat(30) + ".png"
        val n = AiText.safeFileName(long)
        assertTrue("截断后不超过 90 字", n.length <= 90)
        assertTrue(n.endsWith(".png"))
    }

    @Test
    fun `反斜杠与控制字符也不许留`() {
        val n = AiText.safeFileName("a\\b\u0001c.png")
        assertFalse(n.contains("\\"))
        assertFalse(n.contains("\u0001"))
    }
}
