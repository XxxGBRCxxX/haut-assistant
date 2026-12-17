package com.haut.assistant.campusnet

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 深澜 srun 门户一键登录（账号密码只在内存里，不打印）。 */
object SrunLogin {
    const val PORTAL = "http://172.16.154.130"
    const val AC_ID = "1"

    private const val UA = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36"

    fun online(): Pair<Boolean, String> {
        val r = get("$PORTAL/cgi-bin/rad_user_info?callback=${cb()}&_=${System.currentTimeMillis()}")
        if (r == null) return false to "连不上校园网认证服务器（不在校园网时常见）"
        if (r.optString("error") == "ok") {
            val ip = r.optString("online_ip").ifEmpty { r.optString("client_ip") }
            return true to "已在线，IP $ip"
        }
        return false to ("当前不在线：" + (r.optString("error").ifEmpty { "认证服务器没有返回在线信息" }))
    }

    /** 一键登录；返回 (成功, 人话)。失败时尽量给出认证服务器的原话。 */
    fun login(user: String, pass: String, domain: String = ""): Pair<Boolean, String> {
        val u = user.trim()
        if (u.isEmpty() || pass.isEmpty()) return false to "请填校园网账号和密码"
        val info = get("$PORTAL/cgi-bin/rad_user_info?callback=${cb()}&_=${System.currentTimeMillis()}")
            ?: return false to "连不上校园网认证服务器（不在校园网时常见）"
        val ip = info.optString("online_ip").ifEmpty { info.optString("client_ip") }
        if (info.optString("error") == "ok") return true to "已经在线，无需重复登录"
        if (ip.isEmpty()) return false to "没拿到本机认证 IP，请在校园网内重试"
        val username = u + domain
        val ch = get("$PORTAL/cgi-bin/get_challenge?callback=${cb()}&username=${enc(username)}&ip=${enc(ip)}&_=${System.currentTimeMillis()}")
            ?: return false to "拿不到登录挑战（get_challenge）"
        val token = ch.optString("challenge")
        if (token.isEmpty()) return false to "认证服务器没给 challenge：" + ch.optString("error").ifEmpty { "未知原因" }
        val realIp = ch.optString("client_ip").ifEmpty { ip }
        val hmd5 = SrunCrypto.hmacMd5(pass, token)
        val infoField = SrunCrypto.infoField(username, pass, realIp, AC_ID, token)
        val chksum = SrunCrypto.sha1hex(SrunCrypto.chkstr(token, username, hmd5, AC_ID, realIp, 200, 1, infoField))
        val params = listOf(
            "callback=" + cb(),
            "action=login",
            "username=" + enc(username),
            "password=" + enc("{MD5}" + hmd5),
            "ac_id=" + AC_ID,
            "ip=" + enc(realIp),
            "chksum=" + chksum,
            "info=" + enc(infoField),
            "n=200", "type=1",
            "os=" + enc("Android"),
            "name=" + enc("HAUT Assistant"),
            "double_stack=0",
            "_=" + System.currentTimeMillis()
        ).joinToString("&")
        val res = get("$PORTAL/cgi-bin/srun_portal?$params")
            ?: return false to "登录请求没有回包（检查是否仍在校园网内）"
        return if (res.optString("error") == "ok") {
            true to ("已连接：" + res.optString("suc_msg").ifEmpty { "校园网登录成功" })
        } else {
            false to ("登录没成功：" + res.optString("error") + " " + res.optString("error_msg").ifEmpty { res.optString("ploy_msg") })
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    private fun cb(): String = "jQuery" + (10000000 + (Math.random() * 89999999).toLong()) + "_" + System.currentTimeMillis()

    private fun get(url: String): JSONObject? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", "text/javascript, application/javascript, */*")
        c.setRequestProperty("Referer", "$PORTAL/srun_portal_pc?ac_id=$AC_ID&theme=gongda")
        c.setRequestProperty("X-Requested-With", "XMLHttpRequest")
        c.setRequestProperty("Cookie", "lang=zh-CN")
        try {
            val text = (if (c.responseCode in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val body = text.trim().replace(Regex("^[^(]*\\("), "").replace(Regex("\\)\\s*;?\\s*$"), "")
            JSONObject(body)
        } finally { c.disconnect() }
    }.getOrNull()
}
