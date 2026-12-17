package com.haut.assistant.run

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SunRunProgressTest {

    private fun rec(status: Int, dist: String, code: String) = JSONObject()
        .put("runRecordCode", code)
        .put("sunRunRecordStatus", status)
        .put("validDistance", dist)

    @Test fun targetIsFixedSixtyPerTermEvenIfSchoolRuleSaysOtherwise() {
        val rule = JSONObject().put("totalTimes", 45).put("weekMinTimes", 3)
        val p = SunRunProgress.parse(rule, JSONArray())
        assertEquals(60, p.target)
        assertEquals("每学期 60 次", p.targetText)
        assertEquals(0, p.done)
    }

    @Test fun countsOnlyValidRuns() {
        val arr = JSONArray()
            .put(rec(1, "2.1", "a"))
            .put(rec(1, "0", "b"))
            .put(rec(0, "2.0", "c"))
            .put(rec(1, "1.5", "d"))
        val p = SunRunProgress.parse(JSONObject().put("totalTimes", 0), arr)
        assertEquals(2, p.done)
        assertEquals(3, p.percent)
        assertFalse(p.finished)
    }

    @Test fun sixtyValidRunsFinishesTheTerm() {
        val arr = JSONArray()
        repeat(60) { arr.put(rec(1, "2.0", "r$it")) }
        val p = SunRunProgress.parse(null, arr)
        assertEquals(60, p.done)
        assertEquals(100, p.percent)
        assertTrue(p.finished)
    }

    @Test fun recordsOfReadsBothListShapes() {
        val list = JSONArray().put(rec(1, "2.0", "a"))
        val direct = JSONObject().put("data", list)
        assertEquals(1, SunRunLoader.recordsOf(direct).length())
        val wrapped = JSONObject().put("data", JSONObject().put("list", list))
        assertEquals(1, SunRunLoader.recordsOf(wrapped).length())
    }
}
