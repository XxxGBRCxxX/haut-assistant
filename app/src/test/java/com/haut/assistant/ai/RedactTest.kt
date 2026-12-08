package com.haut.assistant.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.49.0：统一脱敏（H3）——三处日志共用一张键表。 */
class RedactTest {

    @Test
    fun `query 里的 token 与密码打码`() {
        val s = Redact.text("https://a.cn/x?token=abcdef123456&password=hunter2&page=2")
        assertFalse(s.contains("abcdef123456"))
        assertFalse(s.contains("hunter2"))
        assertTrue("普通参数要留着", s.contains("page=2"))
    }

    @Test
    fun `json 里的键值打码`() {
        val s = Redact.text("""{"password":"p@ss","sid":"S123456789","name":"张三"}""")
        assertFalse(s.contains("p@ss"))
        assertFalse(s.contains("S123456789"))
        assertTrue(s.contains("张三"))
    }

    @Test
    fun `Cookie 与 Bearer 整段替换`() {
        val s = Redact.text("Cookie: _uid=1; vc3=abc\nAuthorization: Bearer eyJhbGciOi.x")
        assertFalse(s.contains("_uid=1"))
        assertFalse(s.contains("eyJhbGciOi"))
        assertTrue(s.contains("Cookie: ***"))
    }

    @Test
    fun `短值全打码，长值留首尾`() {
        assertTrue(Redact.maskValue("abc").isEmpty().not())
        assertTrue(Redact.maskValue("abc").contains("***"))
        val m = Redact.maskValue("abcdefgh")
        assertTrue(m.startsWith("ab"))
        assertTrue(m.endsWith("gh"))
        assertFalse(m.contains("cdef"))
    }

    @Test
    fun `空串与普通文本不变`() {
        assertTrue(Redact.text("").isEmpty())
        assertTrue(Redact.text("明天有高数课").contains("高数"))
    }
}
