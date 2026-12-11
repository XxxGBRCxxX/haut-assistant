package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `SelfTest`：课程链接解析与教师页地址（2026-12-11）。 */
class SelfTestTest {

    private val stu = "https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/stu" +
        "?courseid=267276061&clazzid=157786342&cpi=568085234&enc=2622831bf6&t=1796974376794&pageHeader=0&v=2"

    @Test
    fun parseGetsBothIds() {
        val c = SelfTest.parse(stu)
        assertEquals("267276061", c.courseId)
        assertEquals("157786342", c.classId)
        assertTrue(c.usable)
    }

    @Test
    fun parseAcceptsCamelCase() {
        val c = SelfTest.parse("https://x/mycourse/stu?courseId=123456&classId=654321")
        assertEquals("123456", c.courseId)
        assertEquals("654321", c.classId)
    }

    @Test
    fun missingClassIsNotUsable() {
        val c = SelfTest.parse("https://x/mycourse/stu?courseid=267276061")
        assertFalse(c.usable)
        assertTrue(SelfTest.hint(c).contains("clazzid"))
    }

    @Test
    fun emptyUrlExplainsWhatToPaste() {
        val c = SelfTest.parse("   ")
        assertFalse(c.usable)
        assertTrue(SelfTest.hint(c).contains("courseid"))
    }

    @Test
    fun teacherUrlSwapsPathOnly() {
        val t = SelfTest.teacherUrl(stu)
        assertTrue(t.contains("/mycourse/teachercourse"))
        // 其余参数必须原样保留（cpi / enc / t 是一次性票据，少一个就不认）
        assertTrue(t.contains("cpi=568085234"))
        assertTrue(t.contains("enc=2622831bf6"))
        assertTrue(t.contains("clazzid=157786342"))
    }

    @Test
    fun idsMustBeDigits() {
        val c = SelfTest.parse("https://x/mycourse/stu?courseid=abc&clazzid=12")
        assertEquals("", c.courseId)
        assertFalse(c.usable)
    }

    @Test
    fun groupChatUrlIsAcceptableWithoutCourseIds() {
        val g = "https://mobilelearn.chaoxing.com/page/group/chat?gid=123&uid=456"
        assertTrue(SelfTest.acceptable(g))
        assertFalse(SelfTest.parse(g).usable)
        assertTrue(SelfTest.isGroup(g))
    }

    @Test
    fun courseUrlIsNotGroup() {
        assertTrue(SelfTest.acceptable(stu))
        assertFalse(SelfTest.isGroup(stu))
    }

    @Test
    fun foreignHostIsRejected() {
        // 学习通 Cookie 只能喂给超星自己的域，别的域一律不打开
        assertFalse(SelfTest.acceptable("https://evil.example.com/page/group/chat?gid=1"))
        assertFalse(SelfTest.acceptable("http://mooc2-ans.chaoxing.com/x"))
    }

    @Test
    fun subdomainIsAccepted() {
        assertTrue(SelfTest.acceptable("https://i.chaoxing.com/base"))
    }
}
