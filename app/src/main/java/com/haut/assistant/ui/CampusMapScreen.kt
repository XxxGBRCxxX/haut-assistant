package com.haut.assistant.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.haut.assistant.ui.common.GdPage

/**
 * 校园地图站点的地址。学校自己的 GIS 站点，`#/` 是它前端的 hash 路由。
 *
 * 写成 private 而不是 public：本文件对外只暴露 [CampusMapScreen] 一个函数，
 * 别的文件不该引这个常量（要用就自己从路由那一层传进来）。
 */
private const val URL = "https://gis.haut.edu.cn/#/"

/**
 * 校园地图：把学校自己的地图站点 [URL] 内置进来。
 *
 * ## 为什么是内置 WebView，不跳系统浏览器
 * 用户要的就是「内置该网站」——从入口点进来应当直接看见地图。
 * 跳浏览器那一步看着只是换了个壳，代价却有三样：
 * 一是多一次「要不要用浏览器打开」的心智负担；
 * 二是浏览历史全留在浏览器那边，用户在站内转了两层之后按返回，
 * 回到应用里看到的还是刚进来的那一页，等于白转；
 * 三是浏览器可能把这个地址丢进自己的多标签里，回来时应用已经被切到后台。
 *
 * ## 为什么错误态要如实说失败
 * 本工程一条硬约定：**失败路径必须说失败**。
 * 打不开就说打不开，并且说清是**哪一类**打不开（域名解析不了 / 连不上 / 等超时 / 握手失败），
 * 而不是拿「暂无内容」把加载失败糊过去 ——「拉不到」和「真的没有」是两件事，
 * 用户对前者该点「再试一次」，对后者该去做别的事。
 * 因此这一页**不画假的空地图**，认不出的错误码也照原样把码报出来、不猜原因。
 *
 * ## 这个站点不归我们管
 * `gis.haut.edu.cn` 是学校自己的域名与服务器（不是第三方内嵌页面），
 * 但页面内容仍然不是本应用维护的。这里**不注入脚本、不改 DOM、不做离线缓存、不屏蔽任何请求**，
 * 只负责把它的页面显示出来。站点改版、维护、停服都不需要本应用发新版，
 * 那时界面上出现的失败提示就是真的失败。
 *
 * ## 没验到的事（如实列上）
 * 这一页只保证「WebView 设置齐了、错误态与人话都在、返回键不会一次退回入口」。
 * **真的没有编译过、也没有在设备上打开过** —— 加载成功的样子、站点是否需要登录、
 * 它有没有对 WebView 做 UA 判断、`#/` 这个 hash 路由能不能被 WebView 撑住，
 * 都要在真机 / 模拟器上过一遍才算数。
 *
 * ## 顶部没有自己的返回箭头
 * 那是 [GdPage] 的活：它按传进来的 [onBack] 画箭头、管无障碍朗读。
 * 这里再画一个会出现两颗箭头。
 *
 * @param onBack 退回上一级（由路由那一层给）。站内还有上一页时不调它，见 [BackHandler]。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CampusMapScreen(onBack: () -> Unit) {
    val context = LocalContext.current

    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf("") }
    var browserHint by remember { mutableStateOf("") }

    /**
     * 交给系统去开（浏览器、其它能接这个 scheme 的应用）。
     *
     * @return true 表示真的丢出去了，false 表示这台设备上没人接得住。
     */
    fun handOffToSystem(target: String): Boolean {
        return try {
            // 带上 NEW_TASK：LocalContext 不保证是 Activity，少了这个标志在非 Activity
            // 上下文上会抛 AndroidRuntimeException，用户看到的就是「点了没反应」。
            // Activity 上下文上这个标志本来就无害。
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(target))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (e: Exception) {
            // 没有能接这个地址的应用（或系统拒绝了这次跳转）：如实说打不开，不崩、也不假装打开了
            browserHint = "这台设备上没有能打开这个地址的应用，打不开。"
            false
        }
    }

    // WebView 只建一次。它自带独立的渲染进程、缓存与 Cookie 存储，
    // 是这一页最重的资源；放在 remember 外面（或 AndroidView 的 factory 里 new）
    // 会被 Compose 的每次重组都新建一个，一路堆积到 OOM。
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            // 站点前端把状态放在 localStorage / sessionStorage 里，不开这个它会一直白屏
            settings.domStorageEnabled = true
            // 地图站点自己带手势与缩放控件，再叠一套系统的捏合缩放会打架
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            webViewClient = campusMapClient(
                onStarted = { loading = true },
                onFinished = { loading = false },
                onFailed = { message ->
                    loading = false
                    failure = message
                },
                onForeignScheme = { target -> handOffToSystem(target) }
            )
        }
    }

    DisposableEffect(webView) {
        webView.loadUrl(URL)
        onDispose {
            // 先把 view 从父容器摘下来再 destroy：destroy() 之后还挂在视图树上，
            // 部分 ROM 下一次布局时会去碰这个已销毁的 WebView。
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.destroy()
        }
    }

    BackHandler {
        // 站内转过就把这一层还给站点自己。若一次返回就关掉整页，
        // 用户看完一栋楼想退回上一层，结果整个地图页没了。
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            onBack()
        }
    }

    GdPage(title = "校园地图", onBack = onBack) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            AndroidView(
                factory = { webView },
                modifier = Modifier.fillMaxSize()
            )

            // 加载中：一条进度条 + 一行说清在等什么。
            // 铺在 WebView 上面而不是替掉它 —— 重试时底下的旧画面还在，不算白等。
            if (loading && failure.isBlank()) {
                Column(Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        text = "正在打开校园地图…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                    )
                }
            }

            // 加载失败：盖住整页（连背景一起铺），不给用户一个「看着像地图、其实是裂图」的画面
            if (failure.isNotBlank()) {
                FailurePane(
                    line = failure,
                    hint = browserHint,
                    onRetry = {
                        failure = ""
                        browserHint = ""
                        loading = true
                        webView.reload()
                    },
                    onBrowser = { handOffToSystem(URL) }
                )
            }
        }
    }
}

/**
 * 站点的 [WebViewClient]：留在应用内、认主框架失败、把其它 scheme 交给系统。
 *
 * 单独抽成函数而不是就地写一个匿名对象，是为了让「哪些回调在改哪一份状态」
 * 一眼看得见 —— 这一页的状态只有三个（加载中 / 失败 / 浏览器提示）。
 *
 * @param onFailed 收到的是**已经翻成人话**的一整句，界面上直接用。
 */
private fun campusMapClient(
    onStarted: () -> Unit,
    onFinished: () -> Unit,
    onFailed: (String) -> Unit,
    onForeignScheme: (String) -> Boolean
): WebViewClient = object : WebViewClient() {

    override fun shouldOverrideUrlLoading(
        view: WebView,
        request: WebResourceRequest
    ): Boolean {
        val scheme = request.url.scheme?.lowercase()
        // http/https 返回 false = 自己加载，留在应用内。
        // 返回 true 会让 WebView 放弃这次跳转，而应用又没接住，用户看到的就是「点了没反应」。
        if (scheme == "http" || scheme == "https") return false
        // 其余 scheme（tel: / mailto: / market: / 学校 App 的自定义 scheme …）交给系统。
        onForeignScheme(request.url.toString())
        return true
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        onStarted()
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        onFinished()
    }

    override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?
    ) {
        // 只认主框架的失败。一张图裂了、一个统计脚本被拦了，不该把整页说成打不开。
        if (request?.isForMainFrame != true) return
        onFailed(failureLine(error))
    }
}

/**
 * 把 WebView 的错误码翻成一句人话（含错误码本身）。
 *
 * 认不出的码**照原样报出来**，不猜原因：猜错了用户就会去修一个根本没坏的开关
 * （比如把「服务器握手失败」说成「没联网」，然后对着 Wi-Fi 折腾半小时）。
 */
private fun failureLine(error: WebResourceError?): String {
    val code = error?.errorCode ?: -1
    val reason = when (code) {
        WebViewClient.ERROR_HOST_LOOKUP -> "解析不了 gis.haut.edu.cn 这个域名，通常是没联网或者 DNS 有问题"
        WebViewClient.ERROR_CONNECT -> "连不上学校的服务器"
        WebViewClient.ERROR_TIMEOUT -> "等学校的服务器回应等超时了"
        WebViewClient.ERROR_BAD_URL -> "地址不对"
        WebViewClient.ERROR_UNSUPPORTED_SCHEME -> "这台设备不支持这个地址用的协议"
        WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> "安全连接没握上手"
        WebViewClient.ERROR_REDIRECT_LOOP -> "页面在几个地址之间来回跳，停不下来"
        WebViewClient.ERROR_IO -> "读数据的时候断了"
        else -> "这台设备说不上来是哪一种原因"
    }
    return "校园地图没打开：$reason（错误码 $code）。"
}

/**
 * 失败态：如实的一句话 + 两条出路。
 *
 * 有背景色是必须的 —— 失败时底下还压着上一次的页面残影，
 * 不铺一层底色就会变成「提示浮在地图上」，看着像还算加载好了。
 *
 * @param hint 「用浏览器打开」刚刚失败时的补充说明，空串表示没有。
 */
@Composable
private fun FailurePane(
    line: String,
    hint: String,
    onRetry: () -> Unit,
    onBrowser: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = line,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
            if (hint.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onRetry) { Text("再试一次") }
                OutlinedButton(onClick = onBrowser) { Text("用浏览器打开") }
            }
        }
    }
}
