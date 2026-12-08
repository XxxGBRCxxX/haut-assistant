package com.haut.assistant.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import javax.crypto.Cipher

/**
 * 正方登录密码加密的对照测试。
 *
 * 这里刻意**自己生成一对密钥**来做往返验证：只有「用前端同样的读法解出来的公钥，
 * 加密之后能用对应的私钥解回原文」才说明我们和 `login.js` 是同一套算法；
 * 只断言「字符串长度是 128 字节」是在测自己的实现，测不出算法对不对。
 */
class ZfLoginCryptoTest {

    /** 前端的 b64tohex：Base64 文本 → 十六进制小写串 */
    @Test
    fun b64ToHexMatchesFrontend() {
        assertEquals("010001", ZfLoginCrypto.b64ToHex("AQAB"))
        assertEquals("", ZfLoginCrypto.b64ToHex(""))
        assertEquals("00ff", ZfLoginCrypto.b64ToHex("AP8="))
    }

    /** 自己造一对 1024 位密钥，按教务下发的格式编码，走一遍加密 → 私钥解密 */
    @Test
    fun encryptRoundTripsWithGeneratedKey() {
        val pair = generate()
        val (modulusB64, exponentB64) = publicParams(pair)
        val mm = ZfLoginCrypto.encrypt("Ha3ut#test-Pwd", modulusB64, exponentB64)
        assertEquals("Ha3ut#test-Pwd", decrypt(pair, mm))
    }

    /** 中文与表情也要能原样回来（密码里的非 ASCII 必须先 UTF-8 编码再加密） */
    @Test
    fun encryptHandlesNonAsciiPassword() {
        val pair = generate()
        val (m, e) = publicParams(pair)
        val pwd = "河南工业大学·密码🔒"
        assertEquals(pwd, decrypt(pair, ZfLoginCrypto.encrypt(pwd, m, e)))
    }

    /** 同一条密码两次加密的结果必须不同：PKCS#1 填充带随机数，否则就是填充没生效 */
    @Test
    fun paddingIsRandomized() {
        val pair = generate()
        val (m, e) = publicParams(pair)
        assertNotEquals(
            ZfLoginCrypto.encrypt("same", m, e),
            ZfLoginCrypto.encrypt("same", m, e)
        )
    }

    /** 真实教务下发的公钥：能拼出 1024 位公钥，密文长度正好 128 字节 */
    @Test
    fun encryptWithRealSchoolKey() {
        val mm = ZfLoginCrypto.encrypt("whatever", REAL_MODULUS, REAL_EXPONENT)
        assertEquals(128, Base64.getDecoder().decode(mm).size)
        val key = ZfLoginCrypto.publicKey(REAL_MODULUS, REAL_EXPONENT)
        assertEquals(1024, key.modulus.bitLength())
        assertEquals(BigInteger("010001", 16), key.publicExponent)
    }

    /** 空密码抛异常而不是回空串：空串提交上去会被当成「密码错误」，用户会一直重试 */
    @Test
    fun emptyPasswordIsRejected() {
        try {
            ZfLoginCrypto.encrypt("", REAL_MODULUS, REAL_EXPONENT)
            fail("空密码应该抛异常")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("空"))
        }
    }

    /** 公钥内容坏了要抛异常，不能让调用方拿到一个「看起来像密文」的字符串提交上去 */
    @Test
    fun brokenKeyThrows() {
        try {
            ZfLoginCrypto.encrypt("x", "这不是 base64", "AQAB")
            fail("坏公钥应该抛异常")
        } catch (e: Exception) {
            assertTrue(e is IllegalArgumentException || e is java.security.GeneralSecurityException)
        }
    }

    // ------------------------------------------------------------ 工具

    private fun generate(): KeyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()

    /**
     * 按教务的格式编码公钥参数。
     *
     * `BigInteger.toByteArray()` 对最高位是 1 的正数会**多补一个 0x00**，
     * 这正是教务 `modulus` 用 Base64 解出来是 128 字节、且第一个字节为 0 的原因
     * （真实值以 `AK...` 开头就是这个道理）。
     */
    private fun publicParams(pair: KeyPair): Pair<String, String> {
        val pub = pair.public as RSAPublicKey
        val enc = Base64.getEncoder()
        return enc.encodeToString(pub.modulus.toByteArray()) to
            enc.encodeToString(pub.publicExponent.toByteArray())
    }

    private fun decrypt(pair: KeyPair, b64: String): String {
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, pair.private)
        return String(cipher.doFinal(Base64.getDecoder().decode(b64)), Charsets.UTF_8)
    }

    private companion object {
        /** 2026-10-13 从 `https://jwglxt.haut.edu.cn/jwglxt/xtgl/login_getPublicKey.html` 实测抓到的原文 */
        const val REAL_MODULUS =
            "AKBERYQSUmrpyVhFFIlfreakc2kBU16ZJE51QYSI/e1xkTE4ta7MRhpKviFkV6FJJMmRqfXKUizFn9dqLDd1uwFpOgfYVB+n6UrFpis3SbrSr5o/3hAfCQGFZAgN2qswHdnOHC1TAmgLyCX+8enZTjMxYxAZby4C8JM5pDwBwyIn"
        const val REAL_EXPONENT = "AQAB"
    }
}
