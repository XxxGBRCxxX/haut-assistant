package com.haut.assistant.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.haut.assistant.campus.SchoolCookieStore
import com.haut.assistant.campus.XgxtPages
import com.haut.assistant.ui.common.GdPage

/**
 * 把学校官网的一页装进应用（2026-12-08，用户 m04427）。
 *
 * 只做「显示 + 带登录态」，**不注入脚本、不自动点按钮**：请假页那条要求的原话是
 * 「不要真实请假请求」，所以连「一键提交」这种便利都不做 —— 页面里的点按全部由用户
 * 自己在官方页面上完成。
 *
 * 登录态：同一套 CAS（`.haut.edu.cn`）下，教务的 Cookie 直接喂给 WebView 的
 * CookieManager；`office.chaoxing.com` 走学习通那一份。**Cookie 只写进内存里的
 * CookieManager，不落盘、不打日志。**
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun EmbeddedWebScreen(
    page: XgxtPages.Page,
    cookieHeader: String,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    var progress by remember { mutableIntStateOf(100) }
    var canGoBack by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf(page.title) }
    // WebView 由 AndroidView 创建，Compose 侧只留一个引用给返回键用
    val holder = remember { arrayOfNulls<WebView>(1) }

    BackHandler(enabled = canGoBack) {
        holder[0]?.let { if (it.canGoBack()) it.goBack() }
    }

    GdPage(title = title, onBack = onBack) { inner ->
        Surface(
            modifier = Modifier.fillMaxSize().padding(inner),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { c ->
                        val host = runCatching { Uri.parse(page.url).host }.getOrNull().orEmpty()
                        WebView(c).apply {
                            holder[0] = this
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            if (host.isNotBlank()) injectCookies("https://$host", cookieHeader)
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest
                                ): Boolean {
                                    val u = request.url
                                    val h = u.host.orEmpty()
                                    val ours = h.endsWith("haut.edu.cn") ||
                                        h.endsWith("chaoxing.com") ||
                                        h.endsWith("chaoxing.cn")
                                    if (!ours) {
                                        // 外站交给系统浏览器，别把应用变成通用浏览器
                                        runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, u)) }
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    canGoBack = view.canGoBack()
                                    view.title?.takeIf { it.isNotBlank() }?.let { title = it }
                                    // 校内站点在这一页里登过之后，把会话抄一份给原生协议层
                                    // （只抄 haut.edu.cn，见 SchoolCookieStore 的说明）。
                                    val here = url ?: page.url
                                    val host = runCatching { Uri.parse(here).host }.getOrNull().orEmpty()
                                    if (SchoolCookieStore.ours(host)) {
                                        val jar = CookieManager.getInstance().getCookie(here).orEmpty()
                                        if (jar.isNotBlank()) SchoolCookieStore.save(c, jar)
                                    }
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            loadUrl(page.url)
                        }
                    }
                )
                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                    )
                }
            }
        }
    }
}

/**
 * 把 `a=b; c=d` 这种 Cookie 头逐条写给 [baseUrl]。
 *
 * 不做「一条通吃」：CookieManager 按域匹配，写到别的域上等于没写。
 */
private fun WebView.injectCookies(baseUrl: String, header: String) {
    if (header.isBlank()) return
    val cm = CookieManager.getInstance()
    header.split(';').forEach { part ->
        val kv = part.trim()
        if (kv.isEmpty() || !kv.contains('=')) return@forEach
        cm.setCookie(baseUrl, kv)
    }
    cm.flush()
}
