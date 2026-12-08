package com.haut.assistant.net

import java.math.BigInteger
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher

/**
 * 正方教务「自带登录页」的密码加密 —— **河工大已经用不到这条路了，保留作回落**。
 *
 * ## 为什么要留着
 * 2026-10-13 用真实账号实测：河工大真正能登录的是学校统一身份认证
 * （`/sso/jhlogin` → `mapp.haut.edu.cn/cas/login`，密码是 `{gilight}_` + Base64 明文），
 * 而这张正方自带登录页（标题「教学管理信息服务平台」，表单里有 `yhm` / `mm` / `csrftoken`）
 * **对任何输入都回同一句「用户名或密码不正确」**：错口令 / 真口令 / 不存在的学号 / 空 body
 * / 乱写 `csrftoken`，八个用例响应逐字节相同 —— 这条路已经不通了，不是密码错。
 * 留着它是因为「学校哪天换回自带页」真发生过，成本只是这一小段代码。
 *
 * ## 前端原样逻辑（`/jwglxt/js/globalweb/login/login.js`）
 * ```js
 * var rsaKey = new RSAKey();
 * rsaKey.setPublic(b64tohex(modulus), b64tohex(exponent));
 * var enPassword = hex2b64(rsaKey.encrypt($("#mm").val()));
 * $("#hidMm").val(enPassword);   // 两个 name=mm 都会被提交
 * ```
 * 也就是说：公钥的 `modulus` / `exponent` 都是 **Base64 编码的大整数字节**，
 * 加密是 **RSA/ECB/PKCS1Padding**，密文先转成十六进制字符串、再把这个十六进制字符串
 * 当字节数组做 Base64。等价于 Java 里常见的
 * `Base64.encode(Cipher("RSA/ECB/PKCS1Padding").doFinal(password))` —— `hex2b64(hex(x))`
 * 与 `base64(x)` 是同一件事（都是把同一串字节换个写法）。
 * 真账号实测：教务回的公钥 `modulus` Base64 解出来是 129 字节（首字节 0x00）⇒ 1024 位、
 * 密文 k = 128 字节、Base64 之后 172 个字符。
 */
object ZfLoginCrypto {

    /**
     * 与前端 `b64tohex` 对齐：Base64 文本 → 十六进制字符串。
     *
     * 界面上用不到它，留着是为了让单测能直接对着前端那两行 JS 断言
     * （`b64tohex("AQAB") == "010001"`），免得以后有人把公钥读法改歪了还没人发现。
     */
    fun b64ToHex(b64: String): String {
        val bytes = Base64.getDecoder().decode(b64.trim())
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4])
            sb.append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    /** 用教务下发的 Base64 公钥参数拼出 RSA 公钥 */
    fun publicKey(modulusB64: String, exponentB64: String): RSAPublicKey {
        val modulus = BigInteger(1, Base64.getDecoder().decode(modulusB64.trim()))
        val exponent = BigInteger(1, Base64.getDecoder().decode(exponentB64.trim()))
        val spec = RSAPublicKeySpec(modulus, exponent)
        return KeyFactory.getInstance(RSA).generatePublic(spec) as RSAPublicKey
    }

    /**
     * 加密明文密码，返回可以直接放进表单 `mm` 字段的 Base64 文本。
     *
     * 密码为空时**抛异常**而不是回空串：空串提交上去会被教务当成「密码错误」，
     * 用户会以为是自己打错了，反复重试（正是那种「越试越糟」的失败）。
     */
    fun encrypt(password: String, modulusB64: String, exponentB64: String): String {
        require(password.isNotEmpty()) { "密码是空的，不能拿去加密" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, publicKey(modulusB64, exponentB64))
        val out = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(out)
    }

    private const val RSA = "RSA"
    private const val TRANSFORMATION = "RSA/ECB/PKCS1Padding"
    private val HEX = "0123456789abcdef".toCharArray()
}
