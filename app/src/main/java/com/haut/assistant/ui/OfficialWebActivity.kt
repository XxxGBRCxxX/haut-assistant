package com.haut.assistant.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast

/**
 * 通用官方网页入口：快递官方登录、生活服务官网、中国大学 MOOC 与完美校园 H5 缴费。
 *
 * 页面里所有账号登录与支付都由官方网页完成，本应用不读取、不保存；
 * weixin:// / alipays:// 交给系统里的微信 / 支付宝处理，不在本地伪造支付结果。
 */
class OfficialWebActivity : Activity() {

    private var web: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val w = WebView(this)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.webChromeClient = WebChromeClient()
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                return intercept(request?.url?.toString().orEmpty())
            }

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                return intercept(url.orEmpty())
            }
        }
        setContentView(w, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        web = w
        w.loadUrl(intent.getStringExtra(EXTRA_URL).orEmpty().ifBlank { "https://www.17wanxiao.com/" })
    }

    private fun intercept(url: String): Boolean {
        val low = url.lowercase()
        val isPay = low.startsWith("weixin://") || low.startsWith("alipays://") || low.startsWith("alipay://") ||
            low.startsWith("upwrp://") || low.startsWith("hbpay://")
        if (!isPay) return false
        return runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrElse {
            Toast.makeText(this, "没有找到对应的支付应用，请先安装微信或支付宝", Toast.LENGTH_SHORT).show()
            true
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val w = web
        if (w != null && w.canGoBack()) w.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        web?.destroy()
        web = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "official_url"
        const val EXTRA_TITLE = "official_title"

        fun open(ctx: Context, title: String, url: String) {
            val i = Intent(ctx, OfficialWebActivity::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_URL, url)
            ctx.startActivity(i)
        }
    }
}
