package com.haut.assistant.xxt

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 学习通（超星）用到的两处加密，纯逻辑、零 android 依赖，可直接单测。
 *
 * ## 一、登录密码
 * `passport2.chaoxing.com/fanyalogin` 要的 `password` 不是明文，而是
 * **AES/ECB/PKCS7 之后的小写十六进制**，密钥是固定串 `u2oh6Vu^HWe4_AES`。
 * 这个密钥写在学习通网页版的 `login.js` 里，全站共用（不随账号变化）。
 *
 * ## 二、签到参数 `enc`
 * `signIn` 除了把经纬度直接放进 query，还要再给一份 `enc`：
 * 把「经纬度 / uid / fid / 姓名 / 地址 / 活动 id」拼成 JSON，用**同一个密钥**做
 * AES/ECB 加密再转十六进制。服务器用它校验「这几个字段有没有被中途改过」。
 *
 * ## 为什么这两处必须与网页版逐字节一致
 * 差一个字节服务器就回 `签到失败`，而且**不告诉你差在哪**。
 * 所以密钥、模式（ECB）、填充（PKCS7）、输出编码（小写 hex）四样都不能改。
 * 单测里钉着一组固定输入的期望值，改实现就会红。
 */
object XxtCrypto {

    /** 学习通全站共用的那一把固定密钥（16 字节，正好一个 AES-128 key）。 */
    const val KEY = "u2oh6Vu^HWe4_AES"

    /**
     * AES/ECB/PKCS7 加密后转小写十六进制。
     *
     * 用 `PKCS5Padding` 这个名字：JCE 里 AES 的 `PKCS5Padding` 与 `PKCS7Padding` 是同一件事
     * （PKCS5 只定义了 8 字节块，JCE 在 AES 上按 PKCS7 处理）。网页版用的是 PKCS7。
     */
    fun aesEcbHex(plain: String, key: String = KEY): String {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"))
        val out = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return out.joinToString("") { b -> "%02x".format(b) }
    }

    /**
     * 登录密码的密文。
     *
     * 单独一个函数而不是让调用方自己拼：密码这条路最容易被人「顺手改成明文」，
     * 留一个名字叫得出用途的入口，改的时候会被看见。
     */
    fun encryptPassword(password: String): String = aesEcbHex(password)

    /**
     * 老登录口 `fanyalogin` 的密码密文：**DES/ECB/PKCS7 + Base64**，密钥 8 字节 `u2oh6Vu^`。
     *
     * 2026-10-23 实测三种写法：AES/ECB+hex 回「参数为空」（服务器根本没解析出 password），
     * DES+Base64 才进到「用户名或密码错误」这一步 —— 说明这个口子只认 DES。
     * 主路径已经换成 v11（明文 `code`），这个只做兜底，别删。
     */
    fun desEcbBase64(password: String, key: String = DES_KEY): String {
        val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "DES"))
        val out = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        return java.util.Base64.getEncoder().encodeToString(out)
    }

    /** `fanyalogin` 的 DES 密钥（8 字节，网页 login.js 里那一串的前 8 位）。 */
    const val DES_KEY = "u2oh6Vu^"

    /**
     * 签到请求里那个 `enc`。
     *
     * 字段名与顺序照公开实现写死（`lat` / `lon` / `uid` / `fid` / `name` / `address` / `activeId`）。
     * **顺序也要一致**：JSON 的键序会影响加密结果，服务器按原串校验。
     *
     * @param lat 纬度（伪造定位就是改这个数，见 `ui/XxtScreen.kt` 的说明）
     * @param lon 经度
     */
    fun enc(
        lat: String,
        lon: String,
        uid: String,
        fid: String,
        name: String,
        address: String,
        activeId: String
    ): String {
        val json = buildString {
            append("{\"lat\":\"").append(esc(lat)).append("\",")
            append("\"lon\":\"").append(esc(lon)).append("\",")
            append("\"uid\":\"").append(esc(uid)).append("\",")
            append("\"fid\":\"").append(esc(fid)).append("\",")
            append("\"name\":\"").append(esc(name)).append("\",")
            append("\"address\":\"").append(esc(address)).append("\",")
            append("\"activeId\":\"").append(esc(activeId)).append("\"}")
        }
        return aesEcbHex(json)
    }

    /** JSON 字符串里最少的转义：反斜杠、双引号、换行、回车、制表。 */
    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\t", "\\t")
}
