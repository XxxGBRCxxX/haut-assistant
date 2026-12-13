package com.haut.assistant.run

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** satoken 兜底规则（2026-12-13）。 */
class SdSessionFieldsTest {

    @Test
    fun `正文里的 satoken 优先`() {
        val j = JSONObject("""{"data":{"token":"t1","satoken":"s1"}}""")
        assertEquals("s1", SdSessionFields.satokenOf(j, "h1"))
    }

    @Test
    fun `正文没有就用响应头`() {
        val j = JSONObject("""{"data":{"token":"t1"}}""")
        assertEquals("h1", SdSessionFields.satokenOf(j, "h1"))
    }

    @Test
    fun `大小写两种键都认`() {
        assertEquals("s2", SdSessionFields.satokenOf(JSONObject("""{"saToken":"s2"}""")))
        assertEquals("s3", SdSessionFields.satokenOf(JSONObject("""{"data":{"sa_token":"s3"}}""")))
    }

    @Test
    fun `顶层也认`() {
        assertEquals("s4", SdSessionFields.satokenOf(JSONObject("""{"satoken":"s4"}""")))
    }

    @Test
    fun `都没有就回空串 不拿 token 冒充`() {
        val j = JSONObject("""{"data":{"token":"t1"}}""")
        assertEquals("", SdSessionFields.satokenOf(j, ""))
    }

    @Test
    fun `空白值不算`() {
        assertEquals("h1", SdSessionFields.satokenOf(JSONObject("""{"data":{"satoken":"   "}}"""), "h1"))
    }

    @Test
    fun `hasInBody 只看正文`() {
        assertTrue(SdSessionFields.hasInBody(JSONObject("""{"data":{"satoken":"s"}}""")))
        assertFalse(SdSessionFields.hasInBody(JSONObject("""{"data":{"token":"t"}}""")))
    }

    @Test
    fun `响应头值会 trim`() {
        assertEquals("h", SdSessionFields.satokenOf(JSONObject("{}"), "  h  "))
    }
}
