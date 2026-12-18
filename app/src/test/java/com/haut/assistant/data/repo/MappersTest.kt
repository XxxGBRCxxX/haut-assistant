package com.haut.assistant.data.repo

import com.haut.assistant.data.model.Semester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [Mappers] 里那几段 JSON 与学期 key 的往返。
 *
 * 这些函数看起来「就是一个 `JSONObject` 调用」，但它们承担的是
 * **成绩明细、成绩单表头、教务信息页**这些「结构每学期都可能变」的数据的持久化。
 * 它们坏掉的表现不是崩溃，而是「上次看还在的明细，这次打开空了」——
 * 所以坏 JSON、空串、二维数组、空 key 这几条边界必须钉住。
 *
 * 本测试**不许 import 任何 Android 类**：跑在 JVM 上，
 * `org.json` 由 `testImplementation` 提供（主源码里没有这个依赖）。
 */
class MappersTest {

    // ------------------------------------------------------------ map 往返

    @Test
    fun emptyMapRoundTripGivesEmptyString() {
        // 空 map 存成空串而不是 {} —— 空串在数据库里更省，读回来也是空 map
        assertEquals("", Mappers.mapToJson(emptyMap()))
        assertEquals(emptyMap<String, String>(), Mappers.jsonToMap(""))
    }

    @Test
    fun mapWithChineseAndSpecialCharsRoundTrip() {
        val m = linkedMapOf(
            "平时成绩" to "90",
            "期末成绩" to "88.5",
            "备注" to "含「实验」环节，成绩按 30% 计",
            "path" to "C:\\成绩\\2024",
            "quote" to "他说：好的",
            "tab" to "a\tb",
            "empty" to ""
        )
        val text = Mappers.mapToJson(m)
        val back = Mappers.jsonToMap(text)
        assertEquals(m.size, back.size)
        for ((k, v) in m) assertEquals("键 $k 的值没原样回来", v, back[k])
    }

    @Test
    fun mapKeyOrderIsPreserved() {
        // 明细成绩在界面上是按教务表头顺序显示的一列一列，
        // 顺序丢了会让「总评 / 平时 / 期末」的位置对不上
        val m = linkedMapOf("总评" to "1", "平时" to "2", "期末" to "3")
        assertEquals(listOf("总评", "平时", "期末"), Mappers.jsonToMap(Mappers.mapToJson(m)).keys.toList())
    }

    @Test
    fun badMapJsonGivesEmptyMap() {
        assertEquals(emptyMap<String, String>(), Mappers.jsonToMap("这不是 JSON"))
        assertEquals(emptyMap<String, String>(), Mappers.jsonToMap("{\"a\": "))
        assertEquals(emptyMap<String, String>(), Mappers.jsonToMap("   "))
    }

    @Test
    fun jsonMapWithNonStringValuesStillGivesText() {
        // 教务偶尔回数字/布尔，optString 会把它们转成文本，不该丢键
        val back = Mappers.jsonToMap("{\"a\":1,\"b\":true,\"c\":null}")
        assertEquals("1", back["a"])
        assertEquals("true", back["b"])
        assertEquals("", back["c"])
    }

    // ------------------------------------------------------------ list 往返

    @Test
    fun listRoundTripAndBadJson() {
        val list = listOf("课程名称", "学分", "成绩")
        assertEquals(list, Mappers.jsonToList(Mappers.listToJson(list)))
        assertTrue(Mappers.jsonToList("").isEmpty())
        assertTrue(Mappers.jsonToList("[1,2").isEmpty())
        assertEquals("", Mappers.listToJson(emptyList()))
    }

    // ------------------------------------------------------------ rows（二维数组）

    @Test
    fun rowsRoundTripKeepsShape() {
        val rows = listOf(
            listOf("高等数学", "5.0", "92"),
            listOf("大学英语「读写」", "3.0", "85.5"),
            listOf("", "", "")
        )
        val back = Mappers.jsonToRows(Mappers.rowsToJson(rows))
        assertEquals(rows.size, back.size)
        for (i in rows.indices) assertEquals("第 $i 行没原样回来", rows[i], back[i])
    }

    @Test
    fun rowsWithBadJsonGivesEmpty() {
        assertTrue(Mappers.jsonToRows("").isEmpty())
        assertTrue(Mappers.jsonToRows("nope").isEmpty())
        assertTrue(Mappers.jsonToRows("[{\"a\":1}").isEmpty())
    }

    @Test
    fun rowsSkipsNonArrayRowsInsteadOfCrashing() {
        // 表头是数组、某一行却是对象时，那一行按空行处理，别的行照常读
        val back = Mappers.jsonToRows("[[\"a\",\"b\"],{\"x\":1},[\"c\"]]")
        assertEquals(3, back.size)
        assertEquals(listOf("a", "b"), back[0])
        assertTrue(back[1].isEmpty())
        assertEquals(listOf("c"), back[2])
    }

    @Test
    fun rowsEmptyOuterAndEmptyInner() {
        assertEquals("[]", Mappers.rowsToJson(emptyList()))
        assertEquals(listOf(emptyList<String>()), Mappers.jsonToRows("[[]]"))
    }

    // ------------------------------------------------------------ 学期 key

    @Test
    fun semesterKeyRoundTrip() {
        val s = Semester("2024", "3", "2024-09-02")
        val back = Mappers.semesterOf(Mappers.semesterKey(s))
        assertEquals("2024", back.xnm)
        assertEquals("3", back.xqm)
        // 起始日**不进 key**（它是另一处偏好），所以这里必然是空
        assertEquals("", back.startDate)
    }

    @Test
    fun semesterKeyFormatIsAtSign() {
        assertEquals("2024@3", Mappers.semesterKey(Semester("2024", "3")))
        assertEquals("2024@12", Mappers.semesterKey(Semester("2024", "12")))
        assertEquals("2023-2024@16", Mappers.semesterKey(Semester("2023-2024", "16")))
    }

    @Test
    fun blankSemesterGivesBlankKeyAndBack() {
        assertEquals("", Mappers.semesterKey(Semester("", "")))
        assertEquals("", Mappers.semesterKey(Semester("  ", "")))
        val back = Mappers.semesterOf("")
        assertEquals("", back.xnm)
        assertEquals("", back.xqm)
    }

    @Test
    fun brokenSemesterKeyDoesNotCrash() {
        // 半个 key（只有学年）按「学期空」读，不抛异常
        val half = Mappers.semesterOf("2024@")
        assertEquals("2024", half.xnm)
        assertEquals("", half.xqm)

        // 多出来的 @ 会被丢掉，取前两段
        val extra = Mappers.semesterOf("2024@3@99")
        assertEquals("2024", extra.xnm)
        assertEquals("3", extra.xqm)

        // 认不出的整串也照样读得出来（键是教务自己给的，不该在这里做白名单）
        assertEquals("garbage", Mappers.semesterOf("garbage").xnm)
    }

    // ------------------------------------------------------------ accountId 拼法

    @Test
    fun accountIdJoinsHostAndStudentNo() {
        assertEquals("jwglxt.haut.edu.cn|20210001", Mappers.accountId("jwglxt.haut.edu.cn", "20210001"))
    }
}
