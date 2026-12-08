package com.haut.assistant.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.8.1 跑步风控摘要 `ext`（`run/RunRisk.kt`）。
 *
 * **向量直接取自 EasyRun v0.1.11 的 `crypto_test.go`**（`TestRunRiskExt881Vectors`）——
 * 也就是说这几组「输入 → 摘要」是官方客户端真实算出来的值，我们算得一样才算对。
 */
class RunRiskTest {

    private val ts = 1_700_000_000_000L
    private val code = "RUN_CODE"
    private val prodSalt = "gveF0ho5CmkyL2xPND2eGA=="
    private val prodToken = "WJjiB9GVuf72Oa76T5M8gA=="
    private val otherSalt = "j4Awp3isK6HR814jqmYAWA=="
    private val otherToken = "v3KC/7HflkGgCuLRDltjZw=="

    @Test
    fun `生产环境 完赛 ext 与官方向量一致`() {
        val got = RunRisk.ext(prodSalt, prodToken, ts, RunRisk.ACTION_FINISH, code, RunRisk.ENV_PRODUCTION)
        assertEquals("029c8d85ac5cb1867e2e6500ae26ba90", got)
    }

    @Test
    fun `生产环境 异常结束 ext 与官方向量一致`() {
        val got = RunRisk.ext(prodSalt, prodToken, ts, RunRisk.ACTION_ABNORMAL_FINISH, code, RunRisk.ENV_PRODUCTION)
        assertEquals("a753b365a54e30db4ad0f9cbaf7f0fa3", got)
    }

    @Test
    fun `非生产密钥也能算出同样的摘要（向量第 3 组）`() {
        val got = RunRisk.ext(otherSalt, otherToken, ts, RunRisk.ACTION_FINISH, code, environment = 10)
        assertEquals("029c8d85ac5cb1867e2e6500ae26ba90", got)
    }

    @Test
    fun `缺 salt 时回空串（此时应当省略 ext）`() {
        assertEquals("", RunRisk.ext("", prodToken, ts, RunRisk.ACTION_FINISH, code))
    }

    @Test
    fun `缺 token 时回空串`() {
        assertEquals("", RunRisk.ext(prodSalt, "", ts, RunRisk.ACTION_FINISH, code))
    }

    @Test
    fun `token 不是合法 base64 时回空串，不抛异常`() {
        assertEquals("", RunRisk.ext(prodSalt, "not-base64", ts, RunRisk.ACTION_FINISH, code))
    }

    @Test
    fun `action 不认识时回空串`() {
        assertEquals("", RunRisk.ext(prodSalt, prodToken, ts, "SUN_UNKNOWN", code))
    }

    @Test
    fun `没有记录号时回空串`() {
        assertEquals("", RunRisk.ext(prodSalt, prodToken, ts, RunRisk.ACTION_FINISH, ""))
    }

    @Test
    fun `同一组输入永远同一个摘要（可复现）`() {
        val a = RunRisk.ext(prodSalt, prodToken, ts, RunRisk.ACTION_FINISH, code)
        val b = RunRisk.ext(prodSalt, prodToken, ts, RunRisk.ACTION_FINISH, code)
        assertEquals(a, b)
        assertEquals(32, a.length)
        assertTrue("不是小写十六进制：" + a, a.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun `时间戳变了摘要就变（记录号只参与非空校验，不进摘要）`() {
        val a = RunRisk.ext(prodSalt, prodToken, ts, RunRisk.ACTION_FINISH, code)
        val b = RunRisk.ext(prodSalt, prodToken, ts + 1, RunRisk.ACTION_FINISH, code)
        assertTrue("时间戳变了摘要却没变", a != b)
        // 与官方实现一致：摘要的输入是 token+salt+action+timestamp，记录号不参与
        val c = RunRisk.ext(prodSalt, prodToken, ts, RunRisk.ACTION_FINISH, "OTHER_CODE")
        assertEquals("记录号不该影响摘要", a, c)
    }

    @Test
    fun `两把风控密钥都是 32 字节`() {
        assertEquals(32, RunRisk.keyOf(RunRisk.ENV_PRODUCTION).size)
        assertEquals(32, RunRisk.keyOf(10).size)
    }
}
