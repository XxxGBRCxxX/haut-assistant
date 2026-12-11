package com.haut.assistant.net.api

import org.json.JSONObject

/**
 * 学习通会话的**落盘**（2026-11-08，为「自动签到」而开的一个例外）。
 *
 * ## 为什么必须改
 * `XxtApi` 原来的设计是 **Cookie 只在内存、绝不落盘**（类头 KDoc 原话：
 * 「学习通的会话票据没必要留在手机上」）。那个决定是对的 —— 但它让「自动签到」**根本不可能**：
 * 进程被杀之后没有登录态，后台起来只能干看着。
 *
 * 所以这里开一个**明确、可控**的例外：
 * - 只有一组 `name=value`（拼好的请求头）+ 用户名 + 学校 id，**不存密码**；
 * - 存进应用私有目录（`filesDir`），卸载即消失，不进任何备份；
 * - **默认 7 天过期**（[MAX_AGE_MS]）：过期就当没有，让用户重新登录一次；
 * - 用户在页面上点「退出登录」时**一并删掉**（见 `XxtScreen` 的退出分支）。
 *
 * ## 存的是「请求头」，不是 Cookie 对象
 * `okhttp3.Cookie` 需要 Domain/Path/Expires 一堆字段，而学习通那四个 cookie 都是
 * `Domain=chaoxing.com`、`Path=/`，恢复时统一按这个规则塞回去就够了。
 * 存成「`_uid=..; fid=..; uf=..; _d=..`」这种字符串，格式稳定、跨版本不会因为 okhttp 升级而失效。
 */
object XxtSession {

    /** 超过这个时间就当会话作废（学习通自己的票据通常也没这么久）。 */
    const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    /** 会话存下来的样子。 */
    data class Saved(
        /** 拼好的请求头：`_uid=..; fid=..; uf=..; _d=..` */
        val header: String,
        val uid: String,
        val fid: String,
        /** 存下来的时刻（毫秒）。 */
        val savedAt: Long
    )

    fun encode(header: String, uid: String, fid: String, savedAt: Long): String {
        val o = JSONObject()
        o.put("header", header.trim())
        o.put("uid", uid.trim())
        o.put("fid", fid.trim())
        o.put("savedAt", savedAt)
        return o.toString()
    }

    /** 解析存档；缺关键字段就回 null（宁可当没登录，也不拿半个会话去签）。 */
    fun parse(text: String): Saved? {
        if (text.isBlank()) return null
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val header = o.optString("header").trim()
        val uid = o.optString("uid").trim()
        if (header.isBlank() || uid.isBlank()) return null
        return Saved(header = header, uid = uid, fid = o.optString("fid").trim(), savedAt = o.optLong("savedAt", 0L))
    }

    /** 这个存档还能用吗（没超龄 + 头部不是空的）。 */
    fun usable(saved: Saved?, nowMs: Long): Boolean {
        if (saved == null) return false
        if (saved.header.isBlank() || saved.uid.isBlank()) return false
        if (saved.savedAt <= 0L) return false
        return nowMs - saved.savedAt <= MAX_AGE_MS
    }

    /**
     * 这份请求头是不是「齐的」——必须含非空的 `_uid` 与 `fid`（2026-12-11）。
     *
     * 为什么单独判：课程列表接口只看这两样。少了任何一样，服务端会回
     * `{"result":0,"msg":"请先登录"}`，界面就会说「拉不到课程」——
     * 而真正的原因是**存下来的会话本来就不全**（老版本存过一份只有 `_d` 的头）。
     * 这种会话不该被当成「登录态已恢复」，而该让用户重登一次。
     */
    fun complete(header: String): Boolean {
        if (header.isBlank()) return false
        var uid = false
        var fid = false
        for (part in header.split(";")) {
            val kv = part.trim()
            val eq = kv.indexOf('=')
            if (eq <= 0) continue
            val name = kv.substring(0, eq).trim()
            val value = kv.substring(eq + 1).trim()
            if (value.isEmpty()) continue
            if (name == "_uid") uid = true
            if (name == "fid") fid = true
        }
        return uid && fid
    }

    /** 给界面看的一句状态（自动签到那边会显示）。 */
    fun describe(saved: Saved?, nowMs: Long): String = when {
        saved == null -> "没有存下来的学习通会话，自动签到会失败；去「账号」页登录一次"
        !usable(saved, nowMs) -> "存下来的学习通会话已经过期（超过 7 天），去「账号」页重新登录一次"
        else -> "会话有效（学号 " + saved.uid + "，存于 " + dayOf(saved.savedAt) + "）"
    }

    /** 只取日期（不写时分：这一天里存的都一样）。 */
    private fun dayOf(ms: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(ms))

    /** 文件名（单账号：一台手机只留最近一次登录的会话）。 */
    const val FILE_NAME = "xxt_session.json"
}
