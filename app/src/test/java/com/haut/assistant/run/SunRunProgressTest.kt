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

    @Test fun targetComesFromSchoolRuleWithSixtyFallback() {
        val rule = JSONObject().put("totalTimes", 45).put("weekMinTimes", 3)
        val p = SunRunProgress.parse(rule, JSONArray())
        assertEquals(45, p.target)
        assertEquals("每学期 45 次", p.targetText)
        assertEquals(0, p.done)
        assertEquals(60, SunRunProgress.parse(JSONObject(), JSONArray()).target)
    }

    @Test fun readsNestedRuleAndServerSummaryDone() {
        val root = JSONObject()
            .put("schoolDemandRule", JSONObject()
                .put("totalTimes", 60)
                .put("weekMinTimes", 0)
                .put("weekMaxTimes", 7))
            .put("studentDoneRuleInfo", JSONObject().put("doneTargetTimes", 14))
        val p = SunRunProgress.parse(root, JSONArray())
        assertEquals(60, p.target)
        assertEquals(14, p.done)
        assertEquals(23, p.percent)
        assertEquals(7, p.weekMax)
    }

    @Test fun fallsBackToRecordsWhenSummaryMissing() {
        val root = JSONObject().put("schoolDemandRule", JSONObject().put("totalTimes", 60))
        val records = JSONArray().put(rec(1, "2005", "a")).put(rec(1, "0", "b"))
        assertEquals(1, SunRunProgress.parse(root, records).done)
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

    @Test fun summaryTakesLargerNestedOrTopLevelValue() {
        val root = JSONObject()
            .put("studentDoneRuleInfo", JSONObject().put("doneTargetTimes", 0))
            .put("doneTargetTimes", 4)
        assertEquals(4, SunRunProgress.parse(root, JSONArray()).done)
    }

    @Test fun zeroSummaryFallsBackToValidRecords() {
        val root = JSONObject()
            .put("studentDoneRuleInfo", JSONObject().put("doneTargetTimes", 0))
            .put("doneTargetTimes", 0)
        val records = JSONArray().put(rec(1, "2.1", "a")).put(rec(1, "2.0", "b"))
        assertEquals(2, SunRunProgress.parse(root, records).done)
    }

    @Test fun readsNumericDistanceAndStringStatus() {
        val o = JSONObject()
            .put("runRecordCode", "a")
            .put("sunRunRecordStatus", "1")
            .put("validDistance", 2.1)
        val p = SunRunProgress.parse(JSONObject(), JSONArray().put(o))
        assertEquals(1, p.done)
    }

    @Test fun countsAliasStatusesAndBooleanValues() {
        val aliasString = JSONObject().put("status", "1").put("validDistance", "2.2")
        val boolean = JSONObject().put("recordStatus", true).put("distance", 2.0)
        val negative = JSONObject().put("sunRunRecordStatus", 1).put("validDistance", "-1")
        val arr = JSONArray().put(aliasString).put(boolean).put(negative)
        assertEquals(2, SunRunProgress.counted(arr))
        assertTrue(SunRunProgress.isCounted(aliasString))
        assertTrue(SunRunProgress.isCounted(boolean))
        assertFalse(SunRunProgress.isCounted(negative))
    }

    @Test fun countedSummaryStillTakesMaxWithRecordCount() {
        val root = JSONObject()
            .put("studentDoneRuleInfo", JSONObject().put("doneTargetTimes", 5))
            .put("doneTargetTimes", 3)
        val arr = JSONArray().put(rec(1, "2.0", "a")).put(rec(1, "2.1", "b"))
            .put(rec(0, "2.0", "c")).put(rec(1, "0", "d"))
        assertEquals(5, SunRunProgress.parse(root, arr).done)
        assertEquals(2, SunRunProgress.counted(arr))
    }

    @Test fun recordsOfReadsBothListShapes() {
        val list = JSONArray().put(rec(1, "2.0", "a"))
        val direct = JSONObject().put("data", list)
        assertEquals(1, SunRunLoader.recordsOf(direct).length())
        val wrapped = JSONObject().put("data", JSONObject().put("list", list))
        assertEquals(1, SunRunLoader.recordsOf(wrapped).length())
    }
}
