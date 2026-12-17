package com.haut.assistant.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.haut.assistant.campus.PageHosts
import com.haut.assistant.campus.PlatformCred
import com.haut.assistant.campus.SchoolCookieStore
import com.haut.assistant.campus.UnipusCourseId
import com.haut.assistant.campus.XgxtPages
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.data.prefs.SecureStore
import com.haut.assistant.platform.UnipusApi
import com.haut.assistant.platform.UnipusCapture
import com.haut.assistant.ui.common.GdPage
import kotlinx.coroutines.delay

/**
 * 把学校官网的一页装进应用（2026-12-08，用户 m04427）。
 *
 * 只做「显示 + 带登录态」，**不自动点按钮**：请假页那条要求的原话是
 * 「不要真实请假请求」，所以连「一键提交」这种便利都不做 —— 页面里的点按全部由用户
 * 自己在官方页面上完成。
 *
 * 登录态：同一套 CAS（`.haut.edu.cn`）下，教务的 Cookie 直接喂给 WebView 的
 * CookieManager；`office.chaoxing.com` 走学习通那一份。**Cookie 只写进内存里的
 * CookieManager，不落盘、不打日志。**
 *
 * ## 2026-12-14 改了两处
 *
 * ①**站内跳转不再写死三个后缀**：判据搬到 [PageHosts.allows]，每个页面自己声明
 * [XgxtPages.Page.inAppHosts]。原来只有 `haut.edu.cn` / `chaoxing.com` / `chaoxing.cn`，
 * 学习平台登录一跳去 `sso.unipus.cn` 就被踢进系统浏览器，看着像「登不进去」。
 * ②**学习平台多一条凭据栏**：页上声明了 [XgxtPages.Page.credKey] 才出现，
 * 「复制手机号 / 复制密码」两颗按钮 —— 第三方登录页要手输，复制比记密码靠谱。
 * 密码进剪贴板 [PlatformCred.CLEAR_MS] 之后自动清，且只清我们放进去的那串。
 *
 * ## 2026-12-14 又改了一处（用户 m02476）
 *
 * ③**U校园 的课程资源 ID 自动捡，不再让用户从地址栏手抄**：只在 `unipus.cn` 的页面上
 * 注入 [UnipusCapture.HOOK_JS] 这个**只读**钩子（包住 `XMLHttpRequest.send` / `fetch`，
 * 扫一遍请求体里的 `courseResourceId`，不改请求、不加头、不重放），命中就落进加密偏好。
 * 地址栏里能看出来的时候（`?courseResourceId=…`、`/courseResourceId/…`、
 * `getCourseResourceInfoById/…`）也认，判据全在 [UnipusCourseId]。
 * **上面那句「不注入脚本」从此只对其它站点成立** —— 校内站与学习通那几家仍然一个字都不注入。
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
            Column(Modifier.fillMaxSize()) {
                val credKey = page.credKey
                if (credKey != null) {
                    CredBar(ctx = ctx, page = page, credKey = credKey)
                }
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
                                // U校园：挂一个只读钩子，把「进课程」时请求里带的
                                // courseResourceId 捡回来（用户 m02476：别再手粘）。
                                if (UnipusCapture.wanted(host)) {
                                    addJavascriptInterface(
                                        UnipusCapture.Bridge(c),
                                        UnipusCapture.JS_NAME
                                    )
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView,
                                        request: WebResourceRequest
                                    ): Boolean {
                                        val u = request.url
                                        val h = u.host.orEmpty()
                                        if (!PageHosts.allows(page.inAppHosts, h)) {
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
                                        // 学习平台那三家（ITEST / U校园 / 学堂在线）用自己的账号：
                                        // 在这页登完之后把 Cookie 抄进加密偏好，给原生协议层读
                                        // （目前只有 U校园 的课程列表在用它，见 platform/UnipusApi.kt）。
                                        if (page.inAppHosts.isNotEmpty() && host.isNotBlank()) {
                                            val jar = CookieManager.getInstance().getCookie(here).orEmpty()
                                            if (jar.isNotBlank()) SecureStore.putCookie(c, host, jar)
                                        }
                                        // U校园 的课程资源 ID：先看地址（查询串 / 路径 / 元信息接口），
                                        // 再补一次只读钩子（页面自己发的请求体里常带这个键）。
                                        captureUnipusId(c, here)
                                        hookUnipusPage(view, here)
                                    }
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress
                                        // U校园 是单页应用：换课程只改 URL、不重开页面，
                                        // onPageFinished 不会再响。进度每跳 25% 顺带看一次地址
                                        // （只读，不改页面、不刷 UI 之外的任何东西）。
                                        if (view != null && newProgress % 25 == 0) {
                                            val here = view.url ?: return
                                            captureUnipusId(c, here)
                                            hookUnipusPage(view, here)
                                        }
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
}

/**
 * 学习平台页顶上的「复制账号 / 复制密码」栏。
 *
 * 读的是统一登录存进 [SecureStore] 的 `<手机号>.<credKey>`。**读不到就如实说**
 * （[PlatformCred.hint] 三种状态各有各的话），不拿空串当密码去复制。
 *
 * 复制之后 [PlatformCred.CLEAR_MS] 毫秒清剪贴板，但只清自己放进去的那串 ——
 * 用户中途复制了别的东西，不能被我抹掉（判据在 [PlatformCred.shouldClear]）。
 */
@Composable
private fun CredBar(ctx: Context, page: XgxtPages.Page, credKey: String) {
    val phone = remember { runCatching { Prefs.loginPhone(ctx) }.getOrDefault("") }
    val pwd = remember(page.key) {
        runCatching {
            if (phone.isBlank()) "" else SecureStore.passwordOf(ctx, phone + "." + credKey)
        }.getOrDefault("")
    }
    var note by remember { mutableStateOf("") }
    var placedAt by remember { mutableLongStateOf(0L) }
    var copied by remember { mutableStateOf("") }

    fun copy(text: String, what: String) {
        if (text.isEmpty()) {
            note = "这一项还没存，没东西可复制。"
            return
        }
        runCatching {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("haut", text))
        }
        copied = text
        placedAt = SystemClock.elapsedRealtime()
        note = PlatformCred.copiedNote(what)
        runCatching { Toast.makeText(ctx, note, Toast.LENGTH_SHORT).show() }
    }

    LaunchedEffect(placedAt) {
        if (placedAt <= 0L) return@LaunchedEffect
        delay(PlatformCred.CLEAR_MS + 50L)
        val cm = runCatching {
            ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        }.getOrNull() ?: return@LaunchedEffect
        val current = runCatching {
            cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
        }.getOrNull().orEmpty()
        if (PlatformCred.shouldClear(placedAt, SystemClock.elapsedRealtime(), current, copied)) {
            clearClip(cm)
            note = "剪贴板里那份已经清掉了。"
        }
    }

    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${page.title} 账号（手机号）",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { copy(phone, "手机号") }) { Text("复制手机号") }
                TextButton(onClick = { copy(pwd, "密码") }) { Text("复制密码") }
            }
            Text(
                note.ifBlank { PlatformCred.hint(phone.isNotBlank(), pwd.isNotBlank()) },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 清空剪贴板。
 *
 * `ClipboardManager.clearPrimaryClip()` 是 **API 28** 才有的（minSdk 26）；老机器上
 * 塞一个空串——效果一样，而且 `setPrimaryClip` 从 API 11 就有。
 */
private fun clearClip(cm: ClipboardManager) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        runCatching { cm.clearPrimaryClip() }
    } else {
        runCatching { cm.setPrimaryClip(ClipData.newPlainText("", "")) }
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

/**
 * U校园：从地址里认课程资源 ID 并记下（认不出就什么都不做，见 [UnipusCourseId]）。
 *
 * 存的位置就是 [UnipusApi.KEY_RESOURCE] —— 与「读课程」页读的是同一个键，
 * 所以从网页回来自动就能读到，不需要用户再点一次保存。
 */
private fun captureUnipusId(ctx: Context, url: String) {
    val rid = UnipusCourseId.fromUrl(url)
    if (rid.isNotEmpty()) UnipusApi.noteCaught(ctx, rid)
}

/**
 * U校园：补一次只读钩子（[UnipusCapture.HOOK_JS]）。
 *
 * 只在 `unipus.cn` 的页面上挂；别的站点一个字都不注入。脚本自己带防重复标记，
 * 一次页面里重复调用不会叠成两层。
 */
private fun hookUnipusPage(view: WebView, url: String) {
    val host = runCatching { Uri.parse(url).host }.getOrNull().orEmpty()
    if (UnipusCapture.wanted(host)) view.evaluateJavascript(UnipusCapture.HOOK_JS, null)
}
