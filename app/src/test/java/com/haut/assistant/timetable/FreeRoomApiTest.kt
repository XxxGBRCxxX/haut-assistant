package com.haut.assistant.timetable

import com.haut.assistant.net.NetResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeRoomApiTest {

    @Test
    fun periodCodeUsesTwoDigitsPerPeriod() {
        assertEquals("0102", FreeRoomApi.periodCode(1, 2))
        assertEquals("0910", FreeRoomApi.periodCode(9, 10))
        assertEquals("0303", FreeRoomApi.periodCode(3, 3))
    }

    @Test
    fun parseReadsWholeSchoolRoomsAndTotal() {
        val body = """
            {"code":0,"totalResult":2,"items":[
              {"cdmc":"F0101","xqmc":"莲花街校区","jxlbmc":"第一教学楼","zws":"120","lc":"1"},
              {"cdm":"F0203","xqm":"莲花街校区","jxlbm":"第二教学楼","cdzrs":60,"lc":"2"}
            ]}
        """.trimIndent()
        val r = FreeRoomApi.parse(body)
        assertTrue(r is NetResult.Ok)
        val data = (r as NetResult.Ok).data
        assertEquals(2, data.rooms.size)
        assertEquals("F0101", data.rooms[0].name)
        assertEquals("第一教学楼", data.rooms[0].building)
        assertEquals("120", data.rooms[0].capacity)
        assertEquals("第二教学楼", data.rooms[1].building)
        assertEquals("60", data.rooms[1].capacity)
        assertEquals("1", data.rooms[0].floor)
        assertEquals("2", data.rooms[1].floor)
        assertEquals(2, data.total)
    }

    @Test
    fun parseDeduplicatesAndFillsMissingFieldsWithEmptyString() {
        val body = """
            {"code":200,"items":[
              {"cdmc":"F0101"},
              {"cdmc":"F0101","zws":"120"},
              {"cdmc":""}
            ]}
        """.trimIndent()
        val data = (FreeRoomApi.parse(body) as NetResult.Ok).data
        assertEquals(1, data.rooms.size)
        assertEquals("", data.rooms[0].building)
        assertEquals("", data.rooms[0].capacity)
    }

    @Test
    fun emptyListIsRealEmptyButHtmlIsFailure() {
        val empty = FreeRoomApi.parse("{\"code\":0,\"items\":[]}")
        assertTrue(empty is NetResult.Ok)
        assertTrue((empty as NetResult.Ok).data.rooms.isEmpty())

        val html = FreeRoomApi.parse("<html><body>登录</body></html>")
        assertTrue(html is NetResult.Failed)
    }

    @Test
    fun serverRejectionIsNotReportedAsNetworkFailure() {
        val r = FreeRoomApi.parse("{\"code\":500,\"msg\":\"参数错误\"}")
        assertTrue(r is NetResult.Rejected)
        assertTrue((r as NetResult.Rejected).message.contains("参数错误"))
    }

    @Test
    fun floorOfPrefersApiFieldAndFallsBackToRoomName() {
        assertEquals("3 层", FreeRoomApi.floorOf(FreeRoomApi.Room("F0305", floor = "3")))
        assertEquals("2 层", FreeRoomApi.floorOf(FreeRoomApi.Room("F0203")))
        assertEquals("1 层", FreeRoomApi.floorOf(FreeRoomApi.Room("F0101")))
        assertEquals("2 层", FreeRoomApi.floorOf(FreeRoomApi.Room("教室5-201")))
        assertEquals("", FreeRoomApi.floorOf(FreeRoomApi.Room("报告厅")))
    }

    @Test
    fun parseCampusIdsFromSelect() {
        val html = """
            <select name="xqh_id" id="xqh_id">
              <option value="">全部校区</option>
              <option value="01" selected>莲花街校区</option>
              <option value='02'>嵩山路校区</option>
            </select>
            <select name="other"><option value="99">别处</option></select>
        """.trimIndent()
        assertEquals(listOf("01", "02"), FreeRoomApi.parseCampusIds(html))
        assertTrue(FreeRoomApi.parseCampusIds("").isEmpty())
    }
}
