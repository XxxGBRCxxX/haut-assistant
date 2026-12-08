package com.haut.assistant.net.api

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ZfJson 的宽松读法。这里的每一条都对应一次真实见过的返回形态
 * （字段改名、数字与字符串混用、null）。
 */
class ZfJsonTest {

    @Test
    fun str_takesFirstNonBlank() {
        val o = JSONObject("""{"cdmcShow":"","cdmc":"A101"}""")
        assertEquals("A101", ZfJson.str(o, "cdmc", "cdmcShow"))
    }

    @Test
    fun str_orderMatters() {
        val o = JSONObject("""{"a":"1","b":"2"}""")
        assertEquals("1", ZfJson.str(o, "a", "b"))
    }

    @Test
    fun str_numberWithoutDecimalPoint() {
        val o = JSONObject("""{"xf":3.0}""")
        // 教务回的学分是 3 还是 3.0 都要读成 "3"，不能让界面出现「3.0 学分」
        assertEquals("3", ZfJson.str(o, "xf"))
    }

    @Test
    fun str_realDecimalKept() {
        val o = JSONObject("""{"xf":2.5}""")
        assertEquals("2.5", ZfJson.str(o, "xf"))
    }

    @Test
    fun str_nullIsMissing() {
        val o = JSONObject("""{"cj":null,"zcj":"88"}""")
        assertEquals("88", ZfJson.str(o, "cj", "zcj"))
    }

    @Test
    fun str_allMissingIsEmpty() {
        assertEquals("", ZfJson.str(JSONObject("{}"), "nope"))
        assertEquals("", ZfJson.str(null, "nope"))
    }

    @Test
    fun str_theLiteralNullStringIsTreatedAsMissing() {
        // 有的教务版本把 null 序列化成字符串 "null"
        assertEquals("", ZfJson.str(JSONObject("""{"cj":"null"}"""), "cj"))
    }

    @Test
    fun int_readsFromStringAndNumber() {
        assertEquals(3, ZfJson.int(JSONObject("""{"xqj":"3"}"""), "xqj"))
        assertEquals(3, ZfJson.int(JSONObject("""{"xqj":3}"""), "xqj"))
        assertEquals(0, ZfJson.int(JSONObject("""{"xqj":"周一"}"""), "xqj"))
    }

    @Test
    fun arr_returnsEmptyWhenNotArray() {
        val o = JSONObject("""{"items":"oops"}""")
        assertEquals(0, ZfJson.arr(o, "items").length())
    }

    @Test
    fun arr_picksSecondKeyWhenFirstMissing() {
        val o = JSONObject("""{"list":[1,2,3]}""")
        assertEquals(3, ZfJson.arr(o, "items", "list").length())
    }

    @Test
    fun rows_skipsNonObjectItems() {
        val a = JSONArray("""[{"a":1},"x",{"b":2}]""")
        assertEquals(2, ZfJson.rows(a).size)
    }

    @Test
    fun flatten_skipsNestedAndEmpty() {
        val o = JSONObject("""{"a":"1","b":"","c":{"d":1},"e":[1],"f":null}""")
        val m = ZfJson.flatten(o)
        assertEquals(1, m.size)
        assertEquals("1", m["a"])
    }

    @Test
    fun success_acceptsAllKnownSpellings() {
        assertTrue(ZfJson.success(JSONObject("""{"success":true}""")))
        assertTrue(ZfJson.success(JSONObject("""{"status":"1"}""")))
        assertTrue(ZfJson.success(JSONObject("""{"result":"success"}""")))
        assertFalse(ZfJson.success(JSONObject("""{"success":false}""")))
        // 认不出必须是 false —— 宁可多说一次「好像没成功」
        assertFalse(ZfJson.success(JSONObject("""{"message":"人数已满"}""")))
        assertFalse(ZfJson.success(null))
    }

    @Test
    fun message_triesSeveralKeys() {
        assertEquals("已满", ZfJson.message(JSONObject("""{"msg":"已满"}""")))
        assertEquals("x", ZfJson.message(JSONObject("""{"errorMessage":"x"}""")))
        assertEquals("", ZfJson.message(JSONObject("{}")))
    }

    @Test
    fun parse_badJsonIsNull() {
        assertEquals(null, ZfJson.parse("不是 json"))
        assertEquals(null, ZfJson.parse(""))
        assertTrue(ZfJson.parse("""{"a":1}""") != null)
    }

    @Test
    fun parse_leadingWhitespaceOk() {
        assertTrue(ZfJson.parse("  \n {\"a\":1}") != null)
    }

    @Test
    fun hasAny_distinguishesMissingFromEmpty() {
        val o = JSONObject("""{"cj":""}""")
        assertTrue(ZfJson.hasAny(o, "cj"))
        assertFalse(ZfJson.hasAny(o, "zcj"))
    }
}
