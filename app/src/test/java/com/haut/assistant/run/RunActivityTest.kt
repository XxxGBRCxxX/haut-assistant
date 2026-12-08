package com.haut.assistant.run

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 活动跑列表的解析（2026-10-27 探到的 `/activity/activityList`）。
 *
 * 为什么要这么小心：本校当天 `data.activityList` 是**空表**，字段名没有实样可对，
 * 所以这些用例钉的是「读不出来的就别装读出来了」——
 * 没有活动码的条目必须丢掉（选了也提交不了），状态码只原样写数字，不猜「进行中」。
 */
class RunActivityTest {

    private fun arr(vararg objs: String): JSONArray {
        val a = JSONArray()
        for (s in objs) a.put(JSONObject(s))
        return a
    }

    @Test
    fun `空表是空表，不编造活动`() {
        assertEquals(emptyList<RunActivity>(), parseActivities(JSONArray()))
        assertEquals(emptyList<RunActivity>(), parseActivities(null))
    }

    @Test
    fun `标准字段都能读出来`() {
        val list = parseActivities(
            arr("""{"activityCode":"A123","activityName":"秋季夜跑","startTime":"2026-10-27 18:00","endTime":"2026-10-27 22:00","targetDistance":2000,"status":1}""")
        )
        assertEquals(1, list.size)
        val a = list[0]
        assertEquals("A123", a.code)
        assertEquals("秋季夜跑", a.name)
        assertEquals("2026-10-27 18:00 ~ 2026-10-27 22:00", a.timeText)
        assertEquals("目标 2000 米", a.distanceText)
        assertEquals("活动状态码 1", a.stateText)
    }

    @Test
    fun `别名也认：activityId 与 code 都能当活动码`() {
        val list = parseActivities(
            arr("""{"activityId":"B1","name":"名单A"}""", """{"code":"C1","title":"名单B"}""")
        )
        assertEquals(listOf("B1", "C1"), list.map { it.code })
        assertEquals(listOf("名单A", "名单B"), list.map { it.name })
    }

    @Test
    fun `没有活动码的条目直接丢掉`() {
        val list = parseActivities(
            arr("""{"activityName":"没码的活动"}""", """{"activityCode":"","activityName":"空码"}""", """{"activityCode":"OK"}""")
        )
        assertEquals(1, list.size)
        assertEquals("OK", list[0].code)
        // 名字没给就用活动码顶上，不留空行
        assertEquals("OK", list[0].name)
    }

    @Test
    fun `时间与目标缺一半时不拼奇怪的句子`() {
        val onlyStart = parseActivities(arr("""{"activityCode":"E1","startTime":"2026-10-27 18:00"}"""))[0]
        assertEquals("从 2026-10-27 18:00", onlyStart.timeText)
        assertEquals("", onlyStart.distanceText)
        val onlyEnd = parseActivities(arr("""{"activityCode":"E2","endTime":"2026-10-27 22:00"}"""))[0]
        assertEquals("到 2026-10-27 22:00", onlyEnd.timeText)
        val none = parseActivities(arr("""{"activityCode":"E3"}"""))[0]
        assertEquals("", none.timeText)
        assertEquals("", none.stateText)
    }

    @Test
    fun `不是对象的元素跳过，不抛异常`() {
        val a = JSONArray()
        a.put("字符串不是对象")
        a.put(JSONObject("""{"activityCode":"OK2"}"""))
        assertEquals(listOf("OK2"), parseActivities(a).map { it.code })
    }

    // ------------------------------------------------------------ 回包形态

    @Test
    fun `实测回包 data activityList 取得到`() {
        val j = JSONObject("""{"code":0,"message":"成功","data":{"activityList":[]}}""")
        val got = activityArrayOf(j)
        assertTrue(got != null)
        assertEquals(0, got!!.length())
    }

    @Test
    fun `data 直接是数组的形态也认`() {
        val j = JSONObject("""{"code":0,"data":[{"activityCode":"X"}]}""")
        assertEquals(1, activityArrayOf(j)!!.length())
    }

    @Test
    fun `三种形态都没有就回 null，不拿空数组冒充`() {
        assertEquals(null, activityArrayOf(JSONObject("""{"code":0,"data":{"title":"免广告活动"}}""")))
        assertEquals(null, activityArrayOf(null))
    }

    // ------------------------------------------------------------ 一行文字

    @Test
    fun `行文字只拼有内容的段`() {
        val full = RunActivity("A", "夜跑", "18:00 ~ 22:00", "目标 2000 米", "活动状态码 1")
        assertEquals("夜跑 · 18:00 ~ 22:00 · 目标 2000 米 · 活动状态码 1", activityLine(full))
        val bare = RunActivity("A", "夜跑", "", "", "")
        assertEquals("夜跑", activityLine(bare))
    }
}
