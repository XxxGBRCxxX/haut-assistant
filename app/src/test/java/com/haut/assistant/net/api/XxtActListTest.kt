package com.haut.assistant.net.api

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「活动列表回包里到底有几条」的判定（`net/api/XxtActList.kt`）。
 *
 * 两条学习通接口的回包结构不一样，换不换备用接口全靠这个判据 —— 所以各种形态都要钉住。
 */
class XxtActListTest {

    private fun j(s: String) = JSONObject(s)

    @Test
    fun `第一条接口的形态 data activeList`() {
        val root = j("""{"result":1,"data":{"activeList":[{"id":"1"},{"id":"2"}]}}""")
        assertEquals(2, XxtActList.countOf(root))
        assertTrue(!XxtActList.isEmpty(root))
    }

    @Test
    fun `第二条接口的形态 data list`() {
        val root = j("""{"msg":"ok","data":{"list":[{"id":"1"}]}}""")
        assertEquals(1, XxtActList.countOf(root))
    }

    @Test
    fun `data 本身就是数组也认`() {
        assertEquals(3, XxtActList.countOf(j("""{"data":[{"id":"1"},{"id":"2"},{"id":"3"}]}""")))
    }

    @Test
    fun `根上直接是 activeList 也认`() {
        assertEquals(2, XxtActList.countOf(j("""{"activeList":[{"id":"1"},{"id":"2"}]}""")))
        assertEquals(1, XxtActList.countOf(j("""{"list":[{"id":"1"}]}""")))
    }

    @Test
    fun `结构完整但列表为空算空`() {
        // 这时必须让调用方去试下一条路，不能把「空列表」当结果
        assertEquals(0, XxtActList.countOf(j("""{"result":1,"data":{"activeList":[]}}""")))
        assertTrue(XxtActList.isEmpty(j("""{"result":1,"data":{"activeList":[]}}""")))
    }

    @Test
    fun `认不出的结构也回 0`() {
        assertEquals(0, XxtActList.countOf(j("""{"result":1,"msg":"ok"}""")))
        assertEquals(0, XxtActList.countOf(j("""{}""")))
        assertEquals(0, XxtActList.countOf(null))
    }

    @Test
    fun `界面那句解释分三种`() {
        assertTrue(XxtActList.describe(null).contains("空"))
        assertTrue(XxtActList.describe(j("""{"data":{"activeList":[{"id":"1"}]}}""")).contains("1 条"))
        assertTrue(XxtActList.describe(j("""{}""")).contains("结构里没有"))
    }
}
