package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「这次签到带哪套课程 id」的判据（2026-12-11 用户报的第二个问题）。
 *
 * 病根：在「所有课程的签到」里点一条时，上方 chip 往往还停在「全部课程」，
 * 于是 courseId 是空串；服务端不知道这条签到属于哪门课。
 */
class SignTargetTest {

    @Test
    fun actIdsWinOverChip() {
        val ids = SignTarget.of(actCourseId = "111", actClassId = "222", pickedCourseId = "333", pickedClassId = "444")
        assertEquals("111", ids.courseId)
        assertEquals("222", ids.classId)
    }

    @Test
    fun chipUsedWhenActHasNone() {
        val ids = SignTarget.of(pickedCourseId = "333", pickedClassId = "444")
        assertEquals("333", ids.courseId)
        assertEquals("444", ids.classId)
    }

    @Test
    fun halfActIdsAreNotUsed() {
        // 只有 courseId 没有 classId：残缺，不能半套用
        val ids = SignTarget.of(actCourseId = "111", pickedCourseId = "333", pickedClassId = "444")
        assertEquals("333", ids.courseId)
        assertEquals("444", ids.classId)
    }

    @Test
    fun nothingKnownStaysEmpty() {
        val ids = SignTarget.of()
        assertEquals("", ids.courseId)
        assertEquals("", ids.classId)
    }

    @Test
    fun neverGuessesFirstCourse() {
        // 没有 id 时不许「退回第一门课」：那会把 A 课的签到记到 B 课名下
        val ids = SignTarget.of(actCourseId = " ", actClassId = " ", pickedCourseId = "", pickedClassId = "")
        assertEquals("", ids.courseId)
    }

    @Test
    fun blankPaddedValuesAreTrimmed() {
        val ids = SignTarget.of(actCourseId = " 111 ", actClassId = " 222 ")
        assertEquals("111", ids.courseId)
        assertEquals("222", ids.classId)
    }

    @Test
    fun hintIsEmptyWhenIdsKnown() {
        assertEquals("", SignTarget.missingHint(SignTarget.Ids("1", "2")))
    }

    @Test
    fun hintExplainsWhenMissing() {
        val hint = SignTarget.missingHint(SignTarget.Ids())
        assertTrue(hint.contains("哪门课"))
    }
}
