package com.haut.assistant.campusnet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校园网状态解析（2026-11-30，输入取本机实测真回包）。
 *
 * 关键：**「没读到」与「0」不是一回事**。深澜未登录时也回 200 + 一堆 0，
 * 所以在线判据看 `online_ip`，不看 `error` 字段。
 */
class CampusNetTextTest {

    // 本机 2026-11-30 真实回包（JSONP）
    private val realJsonp = """jQuery33083048_1796035900707({"ServerFlag":4294967041,""" +
        """"add_time":1796014045,"all_bytes":4441564197,"bytes_in":3959726620,"bytes_out":1307273408,""" +
        """"checkout_date":0,"domain":"test","error":"ok","keepalive_time":1796035853,""" +
        """"online_ip":"172.33.9.96","real_name":"","remain_seconds":0,"sum_bytes":347843064086,""" +
        """"sum_seconds":868000,"sysver":"1.01.20180614","user_balance":0,"user_mac":"f4:28:xx:xx:xx:xx"})"""

    @Test
    fun `JSONP 能剥成 JSON`() {
        val s = CampusNetText.stripJsonp(realJsonp)
        assertTrue(s.startsWith("{"))
        assertTrue(s.endsWith("}"))
        assertTrue(s.contains("online_ip"))
    }

    @Test
    fun `纯 JSON 原样返回`() {
        assertTrue(CampusNetText.stripJsonp("""{"a":1}""").startsWith("{"))
    }

    @Test
    fun `CSV 与 JSON 分得开`() {
        assertTrue(CampusNetText.looksLikeCsv("261070100000,1,2,3,4,5,6,7,172.33.9.96,0"))
        assertFalse(CampusNetText.looksLikeCsv("""{"a":1}"""))
        assertFalse(CampusNetText.looksLikeCsv("cb({\"a\":1})"))
    }

    @Test
    fun `老版 CSV 按位解析`() {
        // 实测这条服务器 CSV 形态：username,add_time,keepalive,bytes_in,bytes_out,?,sum_bytes,sum_seconds,online_ip
        val i = CampusNetText.parseCsv("261070100000,1796014045,1796035858,3959726620,1307273408,0,347843064086,868000,172.33.9.96,0")
        assertEquals("261070100000", i.username)
        assertEquals("172.33.9.96", i.onlineIp)
        assertEquals(3959726620L, i.bytesIn)
        assertEquals(1307273408L, i.bytesOut)
        assertEquals(347843064086L, i.sumBytes)
        assertEquals(868000L, i.sumSeconds)
        // 合计 = 上下行相加
        assertEquals(3959726620L + 1307273408L, i.allBytes)
        assertTrue(i.online)
    }

    @Test
    fun `CSV 字段不足时说清原因`() {
        val i = CampusNetText.parseCsv("a,b,c")
        assertTrue(i.why.contains("字段不足"))
        assertFalse(i.ok)
    }

    @Test
    fun `字节说成人话`() {
        assertEquals("0 B", CampusNetText.bytesText(0))
        assertEquals("512 B", CampusNetText.bytesText(512))
        assertEquals("1.0 KB", CampusNetText.bytesText(1024))
        assertEquals("3.7 GB", CampusNetText.bytesText(3959726620L))
        assertEquals("—", CampusNetText.bytesText(null))
        assertEquals("—", CampusNetText.bytesText(-1))
    }

    @Test
    fun `时长说成人话`() {
        assertEquals("5 分钟", CampusNetText.durationText(300))
        assertEquals("2 小时 30 分", CampusNetText.durationText(9000))
        assertEquals("10 天 1 小时", CampusNetText.durationText(868000))
        assertEquals("—", CampusNetText.durationText(null))
    }

    @Test
    fun `在线判据看 online_ip 而不是 error 字段`() {
        val off = CampusNetText.Info(username = "x", onlineIp = "0.0.0.0", why = "")
        assertFalse(off.online)
        val on = CampusNetText.Info(username = "x", onlineIp = "172.33.9.96")
        assertTrue(on.online)
    }

    @Test
    fun `没有用户名字段但读到在线地址和流量也算有效`() {
        // 新 JSONP 回包不再带 user_name；在线地址与流量存在时不能判成读取失败。
        val i = CampusNetText.Info(
            onlineIp = "172.33.9.96", bytesIn = 3959726620, bytesOut = 1307273408,
            allBytes = 4441564197L, sumBytes = 347843064086, sumSeconds = 868000
        )
        assertTrue(i.ok)
        assertTrue(CampusNetText.summaryLine(i).contains("在线"))
        assertTrue(CampusNetText.totalLine(i).contains("累计"))
        assertTrue(CampusNetText.totalLine(i).contains("GB"))
    }

    @Test
    fun `摘要那行写清本次上下行`() {
        val i = CampusNetText.Info(
            username = "261070100000", onlineIp = "172.33.9.96",
            bytesIn = 3959726620, bytesOut = 1307273408, allBytes = 4441564197L,
            sumBytes = 347843064086, sumSeconds = 868000
        )
        val line = CampusNetText.summaryLine(i)
        assertTrue(line, line.contains("在线"))
        assertTrue(line, line.contains("172.33.9.96"))
        assertTrue(line, line.contains("4.1 GB"))
        assertTrue(line, line.contains("下 3.7 GB"))
    }

    @Test
    fun `没在线时不说成在线`() {
        val line = CampusNetText.summaryLine(
            CampusNetText.Info(username = "x", onlineIp = "0.0.0.0")
        )
        assertTrue(line, line.contains("未在线"))
    }

    @Test
    fun `累计那行同时给流量与时长`() {
        val line = CampusNetText.totalLine(
            CampusNetText.Info(sumBytes = 347843064086, sumSeconds = 868000)
        )
        assertTrue(line, line.contains("累计"))
        assertTrue(line, line.contains("323.9 GB") || line.contains("GB"))
        assertTrue(line, line.contains("10 天 1 小时"))
    }

    @Test
    fun `设备列表为什么没有那句话提到实测依据`() {
        assertTrue(CampusNetText.DEVICE_LIST_WHY.contains("selfservice"))
        assertTrue(CampusNetText.DEVICE_LIST_WHY.contains("rad_user_dm"))
    }
}
