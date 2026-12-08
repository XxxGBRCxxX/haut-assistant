package com.haut.assistant.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.haut.assistant.ai.AiText

/**
 * **用网页登录工大 AI**（2026-11-30）。
 *
 * ## 为什么要有这个页面
 * 电脑上（Node 探针 / 浏览器）走 `mapp.haut.edu.cn` 的 CAS 一路 200；
 * 同样的表单用 OkHttp 从手机提交，CAS 却只回了 `JSESSIONID`、不给 `CASTGC`（登录没被认）。
 * 与其去猜 Jinghua CAS 对表单编码/请求头的怪癖，不如**照浏览器的做法**：
 * 直接把那张登录页放进 WebView，用户在网页里登一次（和电脑上点的一模一样），
 * 登录完成后 CAS 会 302 到 `chat.haut.edu.cn/console/api/auth/cas/callback?…`，
 * 最终落点 URL 里带着 `?access_token=…` —— 把它抠出来就是 Console 票。
 *
 * ## 它只做一件事
 * 把落点 URL 里的 `access_token` 用 `RESULT_OK` 交回去；别的（换 Web 票、发消息）仍在
 * [com.haut.assistant.ai.AiLogin] / [com.haut.assistant.ai.AiChat] 里做。
 *
 * ## 隐私
 * 不注入任何 JS、不读页面内容、不存 Cookie 到磁盘以外的地方（WebView 自己的 Cookie 是内存 + 应用私有目录）；
 * 拿到的票只放在返回值里，由调用方决定放内存还是落库。
 */
class AiWebLoginActivity : Activity() {

    private var web: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val w = WebView(this)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                // 自己处理跳转：一旦落点带票就立刻收工，不再往下加载（省得又跳回首页）
                val url = request?.url?.toString().orEmpty()
                if (grab(url)) return true
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val u = url.orEmpty()
                // 只认 chat 那一侧的落点；CAS / webvpn 的 URL 里没有我们要的票
                if (u.startsWith(AiText.AI_HOST)) {
                    if (grabOrCookie(u)) return
                    finishWithCookies()
                }
            }
        }
        setContentView(w, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        web = w
        w.loadUrl(AiText.loginUrl())
    }

    /** 落点里有没有票；没有就看 Cookie（2026-11-30 实测：票是 Set-Cookie 下来的，不一定在 URL 上）。 */
    private fun allCookies(): String {
        val cm = android.webkit.CookieManager.getInstance()
        val parts = ArrayList<String>()
        for (host in listOf("https://mapp.haut.edu.cn", AiText.AI_HOST)) {
            val c = runCatching { cm.getCookie(host) }.getOrNull().orEmpty()
            if (c.isNotBlank()) parts.add(c)
        }
        return parts.joinToString("; ")
    }

    private fun finishWithCookies(): Boolean {
        val c = allCookies()
        if (c.isBlank()) return false
        setResult(RESULT_OK, Intent().putExtra(EXTRA_COOKIE, c))
        finish()
        return true
    }

    private fun grabOrCookie(url: String): Boolean {
        if (grab(url)) return true
        val cookie = runCatching {
            android.webkit.CookieManager.getInstance().getCookie(AiText.AI_HOST)
        }.getOrNull().orEmpty()
        if (cookie.isBlank()) return false
        val m = Regex("access_token=([A-Za-z0-9_.\\-]+)").find(cookie) ?: return false
        val token = m.groupValues[1]
        if (token.isBlank()) return false
        setResult(RESULT_OK, Intent().putExtra(EXTRA_TOKEN, token))
        finish()
        return true
    }

    /** 落点里有没有票；有就回传并结束。 */
    private fun grab(url: String): Boolean {
        val token = AiText.tokenFromUrl(url)
        if (token.isBlank()) return false
        setResult(RESULT_OK, Intent().putExtra(EXTRA_TOKEN, token))
        finish()
        return true
    }

    override fun onDestroy() {
        web?.stopLoading()
        web?.destroy()
        web = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TOKEN = "console_token"

        /** 浏览器会话 Cookie。 */
        const val EXTRA_COOKIE = "cookie_header"
    }
}
