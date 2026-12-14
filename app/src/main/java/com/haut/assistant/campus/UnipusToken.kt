package com.haut.assistant.campus

import java.util.Base64

/**
 * U校园 SSO 的 JWT 小工具（2026-12-14，纯逻辑，无 Android 依赖）。
 *
 * ## 为什么需要它
 *
 * U校园的云平台接口（`ucloud.unipus.cn`）除了 `Authorization: <jwt>` 之外，还要
 * `u-openid` 头。这个值就写在 jwt 的载荷里（`openId`），不用再单独查一次接口 ——
 * 2026-12-14 实测：带着从 jwt 里解出来的 `openId`，课程列表接口回 `code:1 SUCCESS`；
 * 少了这个头只回 `{"code":500,"msg":"server error!"}`。
 *
 * ## 边界
 *
 * - **不验签**：这里只读载荷，不判断签名对不对。签名对不对由服务端说了算，
 *   我们冒充不了也不需要冒充。
 * - **解不出来就回空串**：cookie 被截断、平台换了字段名，都回空串，调用方据此说
 *   「登录态不完整」，而不是拿半截字符串去请求。
 */
object UnipusToken {

    /** 这串东西像不像一个 JWT（三段、第一段是 JSON、中间段能解出 `{`）。 */
    fun looksJwt(token: String): Boolean {
        val t = token.trim()
        val parts = t.split(".")
        if (parts.size != 3) return false
        val p = payloadOf(t)
        return p.trimStart().startsWith("{")
    }

    /** 从整串 Cookie 头里取 `jwt=` 的值；没有就回空串。 */
    fun jwtFromCookie(cookie: String): String {
        cookie.split(';').forEach { seg ->
            val s = seg.trim()
            if (s.startsWith("jwt=", ignoreCase = true)) return s.substring(4).trim()
        }
        return ""
    }

    /** 载荷原文（已 base64url 解码）。解不出来回空串。 */
    fun payloadOf(token: String): String {
        val parts = token.trim().split(".")
        if (parts.size < 2) return ""
        val raw = parts[1]
        if (raw.isBlank()) return ""
        return runCatching {
            val pad = raw + "=".repeat((4 - raw.length % 4) % 4)
            String(Base64.getUrlDecoder().decode(pad), Charsets.UTF_8)
        }.getOrDefault("")
    }

    /** 读一个字符串字段，例如 `openId` / `username`。没有该字段回空串（**不猜**）。 */
    fun claim(token: String, key: String): String = fieldOf(payloadOf(token), key)

    /** 课程接口要的 `u-openid`。 */
    fun openId(token: String): String = claim(token, "openId")

    /**
     * 在扁平 JSON 文本里找一个字符串字段的值 —— jwt 载荷永远是扁平的，
     * 所以这里不做嵌套处理：找不到就回空串，宁可少一个头，也不瞎猜一个 id 出来。
     */
    internal fun fieldOf(json: String, key: String): String {
        val needle = "\"" + key + "\""
        val at = json.indexOf(needle)
        if (at < 0) return ""
        var i = at + needle.length
        while (i < json.length && json[i].isWhitespace()) i++
        if (i >= json.length || json[i] != ':') return ""
        i++
        while (i < json.length && json[i].isWhitespace()) i++
        if (i >= json.length || json[i] != '"') return ""
        i++
        val sb = StringBuilder()
        while (i < json.length) {
            val c = json[i]
            if (c == '\\' && i + 1 < json.length) {
                sb.append(json[i + 1])
                i += 2
                continue
            }
            if (c == '"') break
            sb.append(c)
            i++
        }
        return sb.toString()
    }
}
