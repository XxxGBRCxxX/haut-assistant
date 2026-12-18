package com.haut.assistant.net.api

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 完美校园水电回包的解析用例。
 *
 * 夹具全部照着**真实回包**的结构写（`astrbot_plugin_haut_jwc/jwc_client.py` 的
 * `unwrap_wanxiao` / `parse_rooms` / `parse_water` 三处 KDoc 里记着原样字段）。
 * 一条都不出网：这里只测「拿到字符串之后怎么读」。
 */
class WanxiaoApiTest {

    /** 真实回包是套娃：外层 code_/body，body 里再是一个 JSON 字符串。 */
    private fun envelope(inner: String, code: String = "0"): String =
        """{"code_":"$code","message_":"","body":${JSONObject.quote(inner)}}"""

    private val roomListInner = """
        {"roomlist":[
          {"roomfullname":"E02公寓电控-1325","roomverify":"102-19--85-1325",
           "detaillist":[{"odd":"196.86","use":"10066.2"}]},
          {"roomfullname":"E02公寓水控-1325","roomverify":"102-19--85-1326",
           "detaillist":[{"odd":"12.30","use":"3.4"}]}
        ]}
    """.trimIndent()

    private val singleRoomInner = """
        {"roomfullname":"E02公寓电控-1325","roomverify":"102-19--85-1325",
         "detaillist":[{"odd":"196.86","use":"10066.2"}]}
    """.trimIndent()

    private val detailInner = """
        {"roomfullname":"E02公寓电控-1325","roomverify":"102-19--85-1325",
         "modlist":[{"devicename":"DDS1351电控","odd":10,"todayuse":2,"price":"0.56",
                     "status":1,"sumbuy":10.0,
                     "weekuselist":[{"date":"10-09","use":1.1},{"date":"10-10","use":2.2},
                                    {"date":"10-11","use":3.3},{"date":"10-12","use":4.4},
                                    {"date":"10-13","use":5.5},{"date":"10-14","use":6.6},
                                    {"date":"10-15","use":7.7},{"date":"10-16","use":8.8}],
                     "monthuselist":[{"yearmonth":"2026-08","monthuse":30.1},
                                     {"yearmonth":"2026-09","monthuse":31.2},
                                     {"yearmonth":"2026-10","monthuse":32.3},
                                     {"yearmonth":"2026-11","monthuse":33.4}]}]}
    """.trimIndent()

    // ---------- unwrap ----------

    @Test
    fun `套娃回包能扒到内层`() {
        val (ok, inner) = WanxiaoApi.unwrap(JSONObject(envelope(roomListInner)))
        assertTrue(ok)
        assertTrue(inner != null && inner.has("roomlist"))
    }

    @Test
    fun `内层 body 已经是对象时也要认`() {
        // 有些部署不会再包一层字符串
        val payload = JSONObject("""{"code_":"0","body":$roomListInner}""")
        val (ok, inner) = WanxiaoApi.unwrap(payload)
        assertTrue(ok)
        assertTrue(inner != null && inner.has("roomlist"))
    }

    @Test
    fun `code 非 0 且非 200 时不算成功`() {
        val (ok, _) = WanxiaoApi.unwrap(JSONObject(envelope(roomListInner, code = "55")))
        assertFalse(ok)
    }

    @Test
    fun `code 200 也算成功`() {
        val (ok, _) = WanxiaoApi.unwrap(JSONObject(envelope(roomListInner, code = "200")))
        assertTrue(ok)
    }

    @Test
    fun `body 不是 JSON 时回 null 而不是抛异常`() {
        val payload = JSONObject("""{"code_":"0","body":"not-json-at-all"}""")
        val (ok, inner) = WanxiaoApi.unwrap(payload)
        assertTrue(ok)
        assertNull(inner)
    }

    @Test
    fun `服务器原话要能读出来`() {
        val p = JSONObject("""{"code_":"55","message_":"无效的参数"}""")
        assertEquals("无效的参数", WanxiaoApi.message(p))
    }

    // ---------- roomList ----------

    @Test
    fun `多间房`() {
        val inner = WanxiaoApi.unwrap(JSONObject(envelope(roomListInner))).second
        val rooms = WanxiaoApi.roomList(inner)
        assertEquals(2, rooms.size)
        assertEquals("E02公寓电控-1325", rooms[0].name)
        assertEquals("102-19--85-1325", rooms[0].verify)
        assertEquals("196.86", rooms[0].odd)
    }

    @Test
    fun `单间房（没有 roomlist 那层）也要认`() {
        val inner = WanxiaoApi.unwrap(JSONObject(envelope(singleRoomInner))).second
        val rooms = WanxiaoApi.roomList(inner)
        assertEquals(1, rooms.size)
        assertEquals("102-19--85-1325", rooms[0].verify)
    }

    @Test
    fun `认不出房间就回空列表 不瞎猜`() {
        val inner = JSONObject("""{"somethingElse":1}""")
        assertTrue(WanxiaoApi.roomList(inner).isEmpty())
    }

    @Test
    fun `没有 roomverify 的房间整条丢掉`() {
        // 没有 roomverify 就没法查详情，留着只会在界面上变成一个点不动的按钮
        val inner = JSONObject("""{"roomlist":[{"roomfullname":"没有编号的房间"}]}""")
        assertTrue(WanxiaoApi.roomList(inner).isEmpty())
    }

    @Test
    fun `房间名缺失时退回用 roomverify`() {
        val inner = JSONObject("""{"roomlist":[{"roomverify":"102-19--85-9"}]}""")
        val rooms = WanxiaoApi.roomList(inner)
        assertEquals("102-19--85-9", rooms[0].name)
    }

    // ---------- waterDetail ----------

    @Test
    fun `详情里的余额与用电都读得出来`() {
        val inner = WanxiaoApi.unwrap(JSONObject(envelope(detailInner))).second
        val w = WanxiaoApi.waterDetail(inner)!!
        assertEquals("E02公寓电控-1325", w.room)
        assertEquals(10.0, w.remainKwh!!, 0.001)
        assertEquals(2.0, w.todayKwh!!, 0.001)
        assertEquals("0.56", w.price)
        assertEquals(10.0, w.boughtKwh!!, 0.001)
        assertEquals(5.6, w.remainYuan!!, 0.001)
        assertEquals(5.6, w.boughtYuan!!, 0.001)
        assertEquals("DDS1351电控", w.device)
    }

    @Test
    fun `近 7 天只留最后 7 条`() {
        val inner = WanxiaoApi.unwrap(JSONObject(envelope(detailInner))).second
        val w = WanxiaoApi.waterDetail(inner)!!
        assertEquals(7, w.week.size)
        // 给的是 8 条（10-09 到 10-16），留下的是后 7 条：10-10 起
        assertEquals("10-10", w.week.first().first)
        assertEquals("10-16", w.week.last().first)
    }

    @Test
    fun `近 3 月只留最后 3 条`() {
        val inner = WanxiaoApi.unwrap(JSONObject(envelope(detailInner))).second
        val w = WanxiaoApi.waterDetail(inner)!!
        assertEquals(3, w.month.size)
        assertEquals("2026-09", w.month.first().first)
    }

    @Test
    fun `认不出的余额回 null 而不是 0`() {
        // 界面上把 null 说成「服务器没给这一项」；写成 0 会让用户以为真没电了
        val inner = JSONObject("""{"roomfullname":"某房间","modlist":[{"devicename":"电控"}]}""")
        val w = WanxiaoApi.waterDetail(inner)!!
        assertNull(w.remainKwh)
        assertNull(w.todayKwh)
        assertNull(w.boughtKwh)
        assertNull(w.remainYuan)
        assertNull(w.boughtYuan)
    }

    @Test
    fun `字符串数字也要能读成数`() {
        val inner = JSONObject(
            """{"roomfullname":"某房间","modlist":[{"odd":"12.5","todayuse":"3.25"}]}"""
        )
        val w = WanxiaoApi.waterDetail(inner)!!
        assertEquals(12.5, w.remainKwh!!, 0.001)
        assertEquals(3.25, w.todayKwh!!, 0.001)
        assertNull(w.remainYuan)
    }

    @Test
    fun `完全没有房间信息时回 null`() {
        assertNull(WanxiaoApi.waterDetail(JSONObject("""{"modlist":[]}""")))
    }
}
