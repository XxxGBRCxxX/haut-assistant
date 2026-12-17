package com.haut.assistant.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.haut.assistant.ui.common.GdBackPage

/** 学信网官方页面：登录、学籍查询与学历查询都在官网内完成，本应用不保存登录凭据。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ChsiScreen(vm: RootViewModel) {
    GdBackPage(nav = vm.nav, title = "学信网学籍学历") { inner ->
        Box(modifier = Modifier.fillMaxSize().padding(inner)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val web = WebView(ctx)
                    web.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    CookieManager.getInstance().apply {
                        setAcceptCookie(true)
                        setAcceptThirdPartyCookies(web, true)
                    }
                    web.webViewClient = WebViewClient()
                    web.webChromeClient = WebChromeClient()
                    web.loadUrl("https://my.chsi.com.cn/archive/index.jsp")
                    web
                }
            )
        }
    }
}
