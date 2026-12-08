package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工大 AI 的上传限制与多应用（2026-12-01 从 `/api/parameters` 与 `/console/api/apps` 实测出来的）。
 *
 * 网络那一跳在单测里跑不了，这里钉的是**默认值必须与实测一致**——
 * 一旦有人手改默认值，前置校验就会和服务端对不上，用户会看到"明明没超限却传不上"。
 */
class AiLimitsTest {

    @Test
    fun `默认限制与服务器实测一致`() {
        val l = AiChat.Limits()
        assertEquals("单文件 15MB", 15, l.maxFileMb)
        assertEquals("图片 10MB", 10, l.maxImageMb)
        assertEquals("最多 10 个", 10, l.maxCount)
        assertEquals("一次批量 5 个", 5, l.maxBatch)
        assertTrue(l.allowedTypes.contains("image"))
        assertTrue(l.allowedTypes.contains("document"))
    }

    @Test
    fun `应用对象带 code 名字与模式`() {
        val a = AiChat.RemoteApp("njksO0DCoUuTui5F", "李旭洋文件翻译", "advanced-chat")
        assertEquals("njksO0DCoUuTui5F", a.code)
        assertTrue(a.mode.contains("chat"))
    }

    @Test
    fun `没票时应用列表回空而不是编一个`() {
        assertTrue(AiChat.appList("").isEmpty())
    }
}
