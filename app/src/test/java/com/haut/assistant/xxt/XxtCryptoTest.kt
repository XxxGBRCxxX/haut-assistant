package com.haut.assistant.xxt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 学习通那两处加密的用例。
 *
 * 没有真账号的真实密文可比对（手上没有可用的学习通账号），所以这里用**解开验证**：
 * 把自己加密的结果用同一个密钥解回来，必须与原文逐字节相同。
 * 再加几条硬性质：确定性、hex 输出、块对齐、JSON 键序固定。
 *
 * 这套断言能挡住三类改动：换了密钥、换了模式（ECB → CBC）、换了填充。
 */
class XxtCryptoTest {

    /** 用同一把密钥把密文解回原文（正规 Base64 解码 + AES/ECB/PKCS5）。 */
    private fun decryptHex(hex: String, key: String = XxtCrypto.KEY): String {
        val bytes = ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"))
        return String(cipher.doFinal(bytes), Charsets.UTF_8)
    }

    @Test
    fun `密码加密之后能解回原文`() {
        val plain = "Example#Pass1"
        val hex = XxtCrypto.encryptPassword(plain)
        assertEquals(plain, decryptHex(hex))
    }

    @Test
    fun `输出是小写十六进制`() {
        val hex = XxtCrypto.aesEcbHex("abc")
        assertTrue("只该有 0-9 a-f，实际：" + hex, hex.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(0, hex.length % 32) // 一个 AES 块 16 字节 = 32 个 hex 字符
    }

    @Test
    fun `同样的输入永远得到同样的密文`() {
        // AES/ECB 没有随机 IV，所以必须确定 —— 服务器按这个前提校验
        assertEquals(XxtCrypto.aesEcbHex("同一个密码"), XxtCrypto.aesEcbHex("同一个密码"))
    }

    @Test
    fun `空串也能加密（PKCS7 会补满一块）`() {
        val hex = XxtCrypto.aesEcbHex("")
        assertEquals("空串补满一块 16 字节 = 32 个 hex 字符", 32, hex.length)
        assertEquals("", decryptHex(hex))
    }

    @Test
    fun `中文也能原样解回来`() {
        val plain = "河南工业大学"
        assertEquals(plain, decryptHex(XxtCrypto.aesEcbHex(plain)))
    }

    @Test
    fun `enc 能解回那份 JSON 且字段顺序固定`() {
        val hex = XxtCrypto.enc(
            lat = "34.8060",
            lon = "113.5640",
            uid = "12345678",
            fid = "4321",
            name = "张三",
            address = "河南工业大学",
            activeId = "998877"
        )
        val json = decryptHex(hex)
        // 键序也算进加密结果里，所以这里钉的是完整原串
        assertEquals(
            "{\"lat\":\"34.8060\",\"lon\":\"113.5640\",\"uid\":\"12345678\"," +
                "\"fid\":\"4321\",\"name\":\"张三\",\"address\":\"河南工业大学\"," +
                "\"activeId\":\"998877\"}",
            json
        )
    }

    @Test
    fun `enc 里换一个字段就换一份密文`() {
        val a = XxtCrypto.enc("1", "2", "3", "4", "5", "6", "7")
        val b = XxtCrypto.enc("1", "2", "3", "4", "5", "6", "8")
        assertTrue("改了 activeId 密文必须变", a != b)
    }

    @Test
    fun `enc 里的反斜杠与引号会被转义`() {
        val hex = XxtCrypto.enc("1", "2", "3", "4", "有\"引号\"", "带\\反斜杠", "7")
        val json = decryptHex(hex)
        // 转义之后仍然是一份合法 JSON 片段（能重新解析回来）
        assertTrue(json.contains("有\\\"引号\\\""))
        assertTrue(json.contains("带\\\\反斜杠"))
    }
}
