package com.haut.assistant.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 校内检索与刷题宝典的地址（2026-12-13）：两条都必须是 https、同一个站、不重复。 */
class StudyLinksTest {

    @Test
    fun `两条都用 https 且挂在个人站上`() {
        StudyLinks.ALL.forEach { (name, url) ->
            assertTrue(name, url.startsWith("https://"))
            assertTrue(name, url.startsWith(StudyLinks.HOST))
        }
    }

    @Test
    fun `检索与题库路径固定`() {
        assertEquals("https://XxxGBRCxxX.github.io/hs/", StudyLinks.SEARCH)
        assertEquals("https://XxxGBRCxxX.github.io/tiku/", StudyLinks.TIKU)
    }

    @Test
    fun `两条地址不重复 说明都不为空`() {
        assertEquals(2, StudyLinks.ALL.map { it.second }.toSet().size)
        assertTrue(StudyLinks.SEARCH_NOTE.isNotBlank())
        assertTrue(StudyLinks.TIKU_NOTE.isNotBlank())
    }
}
