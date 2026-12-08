package com.haut.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.38.0：三类日志的命名与标题（导出到下载、按天保存、分享标题共用这一份）。
 */
class LogFilesTest {

    // 2026-12-02 13:50:00 北京时间对应的毫秒值不好写死，用「同一天的两个时刻」验相对性质
    private val day = LogFiles.day()
    private val compact = LogFiles.compactDay()

    @Test
    fun `导出文件名带类型与日期`() {
        val net = LogFiles.exportName(LogFiles.Kind.NET)
        assertTrue(net.startsWith("haut-netlog-"))
        assertTrue(net.endsWith(".txt"))
        assertTrue(net.contains(day))
        assertTrue(LogFiles.exportName(LogFiles.Kind.APP).startsWith("haut-applog-"))
        assertTrue(LogFiles.exportName(LogFiles.Kind.CRASH).startsWith("haut-crashlog-"))
    }

    @Test
    fun `按天文件名用紧凑日期`() {
        assertEquals("netlog-" + compact + ".txt", LogFiles.dailyName(LogFiles.Kind.NET))
        assertEquals("applog-" + compact + ".txt", LogFiles.dailyName(LogFiles.Kind.APP))
        assertEquals("crashlog-" + compact + ".txt", LogFiles.dailyName(LogFiles.Kind.CRASH))
    }

    @Test
    fun `调试包名以 debug 开头且是 zip`() {
        val n = LogFiles.bundleName()
        assertTrue(n.startsWith("debug-"))
        assertTrue(n.endsWith(".zip"))
        // 20261202-135000 这种形状：4 位年 + 2 月 + 2 日 + 2 时 + 2 分 + 2 秒
        val body = n.removePrefix("debug-").removeSuffix(".zip")
        assertEquals(8 + 1 + 6, body.length)
        assertTrue(body[8] == '-')
    }

    @Test
    fun `分享标题带类型与日期`() {
        assertEquals("网络日志 · " + day, LogFiles.shareTitle(LogFiles.Kind.NET))
        assertEquals("崩溃日志 · " + day, LogFiles.shareTitle(LogFiles.Kind.CRASH))
    }

    @Test
    fun `摘要说清条数与日期`() {
        val s = LogFiles.summary(LogFiles.Kind.APP, 12)
        assertTrue(s.contains("软件日志"))
        assertTrue(s.contains("12 条"))
        assertTrue(s.contains(day))
    }

    @Test
    fun `三类日志的名字互不冲突`() {
        val names = LogFiles.Kind.values().map { LogFiles.exportName(it) }.toSet()
        assertEquals(3, names.size)
        val daily = LogFiles.Kind.values().map { LogFiles.dailyName(it) }.toSet()
        assertEquals(3, daily.size)
    }
}
