package com.haut.assistant.lib

import android.content.Context

/**
 * 图书馆的登录态存哪儿（**不含密码**）。
 *
 * 存四样：
 * - `wslib_token_<账号>`：智慧空间登录后服务器给的 `token`（RuoYi 的 Bearer，丢了就重登一次）
 * - `cookies_opac_<账号>`：书目检索域的 Cookie（一行一条，格式见 [LibHttp.snapshot]）
 * - `cookies_wslib_<账号>`：智慧空间域的 Cookie
 * - `cookies_webvpn_<账号>`：学校 WebVPN 的会话票据（校外走代理那条路的入场券，两个站共用）
 *
 * **为什么单独一个偏好文件**：教务那套 Cookie 在 `gongda_sessions`（`data/prefs/SessionRepo.kt`），
 * 结构不同（那边还要 `expiresAt`）；图书馆的登录态丢了没有任何损失（重登一次即可），
 * 混进教务文件只会让两边的清理逻辑互相牵制。
 *
 * 密码**一个字节都不存这里** —— 智慧空间与统一认证共用一个密码，那个走
 * `data/crypto/CredentialVault.kt`（教务登录时已经存过）。
 */
object LibSession {

    private const val FILE = "library_session"

    private const val KEY_TOKEN = "wslib_token_"
    private const val KEY_COOKIES_OPAC = "cookies_opac_"
    private const val KEY_COOKIES_WSLIB = "cookies_wslib_"

    /**
     * 学校 WebVPN 的会话票据（`my_client_ticket`，见 `WebVpn.COOKIE`）。
     *
     * 与上面两套**分开一份**：它不是图书馆任何一个站发的，而是「校外走代理」这条路的入场券，
     * 两个站共用同一张。实测它只有约 59 分钟寿命，过期之后代理请求会被弹回 WebVPN 的登录页。
     */
    private const val KEY_COOKIES_WEBVPN = "cookies_webvpn_"

    private fun pref(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // ------------------------------------------------------------ token

    fun token(ctx: Context, accountId: Long): String =
        pref(ctx).getString(KEY_TOKEN + accountId, "").orEmpty()

    fun saveToken(ctx: Context, accountId: Long, token: String) {
        pref(ctx).edit().putString(KEY_TOKEN + accountId, token).apply()
    }

    fun clearToken(ctx: Context, accountId: Long) {
        pref(ctx).edit().remove(KEY_TOKEN + accountId).apply()
    }

    // ------------------------------------------------------------ cookies

    const val SITE_OPAC = "opac"
    const val SITE_WSLIB = "wslib"

    /** 学校 WebVPN 的会话票据（两个站共用一张，校外走代理那条路要用） */
    const val SITE_WEBVPN = "webvpn"

    fun cookies(ctx: Context, accountId: Long, site: String): List<String> {
        val raw = pref(ctx).getString(keyCookies(site) + accountId, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").filter { it.isNotBlank() }
    }

    fun saveCookies(ctx: Context, accountId: Long, site: String, lines: List<String>) {
        val p = pref(ctx).edit()
        if (lines.isEmpty()) p.remove(keyCookies(site) + accountId)
        else p.putString(keyCookies(site) + accountId, lines.joinToString("\n"))
        p.apply()
    }

    /** 退出「图书馆」这一侧的登录（不动教务会话、不动密码保险柜） */
    fun clear(ctx: Context, accountId: Long) {
        pref(ctx).edit()
            .remove(KEY_TOKEN + accountId)
            .remove(KEY_COOKIES_OPAC + accountId)
            .remove(KEY_COOKIES_WSLIB + accountId)
            .remove(KEY_COOKIES_WEBVPN + accountId)
            .apply()
    }

    private fun keyCookies(site: String): String = when (site) {
        SITE_WSLIB -> KEY_COOKIES_WSLIB
        SITE_WEBVPN -> KEY_COOKIES_WEBVPN
        else -> KEY_COOKIES_OPAC
    }
}
