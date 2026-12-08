package com.haut.assistant.ui

import com.haut.assistant.data.model.InfoPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 教务信息列表与那一页顶上说明文字的纯逻辑单测。
 *
 * 钉的是三件事：**认不出的教务页不许编「能查到什么」**、**详情页顶上要说清这是哪一页**
 * （教务没给标题就如实说没给）、**列表要先交代这一列是什么、从哪儿来**。
 */
class InfoListTextTest {

    private fun page(key: String, title: String): InfoPage =
        InfoPage(key = key, title = title, path = "/jwglxt/xsxxx/xsxxx_cxXsxx.html?gnmkdm=N1051")

    @Test
    fun `认不出的教务页不给它编能查到什么`() {
        assertEquals("", whatYouGet("area_one"))
        assertTrue(whatYouGet("student_info").isNotEmpty())
        assertTrue(whatYouGet("warn_truant").isNotEmpty())
        assertTrue(whatYouGet("elective_credit").isNotEmpty())
    }

    @Test
    fun `详情页顶上那一行说清这一页是什么从哪儿来`() {
        assertEquals(
            "来源：教务系统里的「个人信息」 · 这一页能查到：学号、姓名、学院专业、班级、入学时间与教务照片",
            pageSourceLine(page("student_info", "个人信息"))
        )
    }

    @Test
    fun `教务没给标题就如实说没给标题`() {
        assertTrue(pageSourceLine(page("student_info", "")).contains("教务没给这一页标题"))
    }

    @Test
    fun `认不出的页只说来源不编能查到什么`() {
        assertEquals(
            "来源：教务系统里的「教务新加的页」",
            pageSourceLine(page("area_new", "教务新加的页"))
        )
    }

    @Test
    fun `列表说明讲清这一列是什么与最近拉取是谁的时间`() {
        assertTrue(listNote().contains("教务系统"))
        assertTrue(listNote().contains("最近拉取"))
    }
}
