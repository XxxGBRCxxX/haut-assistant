package com.haut.assistant.xxt

import com.haut.assistant.net.api.XxtApi
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class XxtCacheCodecTest {
    @Test
    fun coursesRoundTripAndSkipMissingIds() {
        val list = listOf(
            XxtApi.Course("1001", "2001", "高等数学", "张老师", "cpi-1"),
            XxtApi.Course("1002", "2002", "大学英语", "李老师", "")
        )
        assertEquals(list, XxtCacheCodec.decodeCourses(XxtCacheCodec.encodeCourses(list)))
        val bad = JSONArray().put(JSONObject().put("courseId", "1").put("classId", "")).toString()
        assertEquals(0, XxtCacheCodec.decodeCourses(bad)?.size)
        assertNull(XxtCacheCodec.decodeCourses("{"))
    }

    @Test
    fun noticePageRoundTrip() {
        val notice = XxtNoticeList.Notice(
            id = "n1", title = "作业提醒", kind = "作业", time = "2026-12-19 10:00:00",
            read = true, course = "高等数学", url = "https://example.test/w",
            deadline = "2026-12-20 23:59", content = "第一行\n第二行"
        )
        val page = XxtNoticeList.Page(listOf(notice), "cursor-9", false)
        assertEquals(page, XxtCacheCodec.decodeNoticePage(XxtCacheCodec.encodeNoticePage(page)))
        assertNull(XxtCacheCodec.decodeNoticePage("{}"))
    }

    @Test
    fun workTasksAndPointScanRoundTrip() {
        val tasks = listOf(
            XxtWorkText.Task("第一次作业", "未交", "w1", "a1", "https://example.test/w1"),
            XxtWorkText.Task("期中考试", "已完成")
        )
        val json = XxtCacheCodec.encodeTasks(tasks)
        assertEquals(tasks, XxtCacheCodec.decodeTasks(json))
        assertNull(XxtCacheCodec.decodeTasks(null))

        val scan = XxtWorkText.PointScan(
            points = listOf(
                XxtWorkText.Point("第一章", "视频一", "视频", true),
                XxtWorkText.Point("第一章", "测验一", "测验", false),
                XxtWorkText.Point("第二章", "文档一", "文档", null)
            ),
            chapters = 2,
            failedChapters = 1
        )
        assertEquals(scan, XxtCacheCodec.decodePointScan(XxtCacheCodec.encodePointScan(scan)))
        assertNull(XxtCacheCodec.decodePointScan(null))
    }
}
