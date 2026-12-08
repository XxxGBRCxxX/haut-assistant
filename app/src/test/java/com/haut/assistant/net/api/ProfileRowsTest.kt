package com.haut.assistant.net.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ProfileRows] 的判据：补空缺、不覆盖、不造占位。
 */
class ProfileRowsTest {

    private fun row(label: String, value: String) = listOf(label, value)

    @Test
    fun 猜到的姓名与学院补在最前面() {
        val rows = listOf(row("学号", "202300000000"))
        val merged = ProfileRows.merge(rows, ProfileGuess.Found("张三", "信息科学与工程学院"))
        assertEquals(listOf(row("姓名", "张三"), row("学院", "信息科学与工程学院"), row("学号", "202300000000")), merged)
    }

    @Test
    fun 表格里已有姓名就不覆盖() {
        val rows = listOf(row("姓名", "李四"), row("学号", "1"))
        val merged = ProfileRows.merge(rows, ProfileGuess.Found("张三", ""))
        assertEquals(rows, merged)
        assertTrue(ProfileRows.hasName(rows))
    }

    @Test
    fun 学院名称所在学院这类列名也算已有() {
        assertTrue(ProfileRows.hasCollege(listOf(row("学院名称", "信息科学与工程学院"))))
        assertTrue(ProfileRows.hasCollege(listOf(row("所在学院", "计算机学院"))))
        assertFalse(ProfileRows.hasCollege(listOf(row("专业", "计算机科学与技术"))))
    }

    @Test
    fun 冒号在列名后面也算姓名行() {
        assertTrue(ProfileRows.hasName(listOf(row("姓名：", "张三"))))
        assertTrue(ProfileRows.hasName(listOf(row(" 姓名 ", "张三"))))
    }

    @Test
    fun 只有一列的行不算姓名行() {
        assertFalse(ProfileRows.hasName(listOf(listOf("姓名"))))
        assertFalse(ProfileRows.hasCollege(listOf(listOf("学院"))))
    }

    @Test
    fun 什么都没猜到就原样返回() {
        val rows = listOf(row("学号", "1"))
        assertEquals(rows, ProfileRows.merge(rows, ProfileGuess.Found("", "")))
    }

    @Test
    fun 只猜到姓名只补姓名() {
        val rows = listOf(row("学号", "1"))
        assertEquals(
            listOf(row("姓名", "张三"), row("学号", "1")),
            ProfileRows.merge(rows, ProfileGuess.Found("张三", ""))
        )
    }

    @Test
    fun 已有姓名时新猜到的学院仍然会被补上() {
        val rows = listOf(row("姓名", "李四"), row("学号", "1"))
        val merged = ProfileRows.merge(rows, ProfileGuess.Found("张三", "信息科学与工程学院"))
        assertEquals(
            listOf(row("学院", "信息科学与工程学院"), row("姓名", "李四"), row("学号", "1")),
            merged
        )
    }

    @Test
    fun 空白名字不会被写进去() {
        val rows = listOf(row("学号", "1"))
        val merged = ProfileRows.merge(rows, ProfileGuess.Found("   ", "计算机学院"))
        assertEquals(listOf(row("学院", "计算机学院"), row("学号", "1")), merged)
    }
}
