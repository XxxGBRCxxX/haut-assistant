package com.haut.assistant.ui

import android.annotation.SuppressLint
import android.graphics.Color as AColor
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.MaterialTheme

/**
 * **在气泡里渲染一段 HTML**（2026-12-03 用户要求「支持渲染 html」）。
 *
 * ## 为什么用 WebView
 * Compose 没有原生 HTML 渲染；`Html.fromHtml` 只认最基础的标签，表格/布局/图片全丢。
 * WebView 能按浏览器的方式排，且系统自带、不用加依赖。
 *
 * ## 三条安全线
 * 1. **关 JavaScript**：模型生成的 HTML 里可能带 `<script>`，一律不执行；
 * 2. **禁文件访问 / 禁 content 访问**；
 * 3. **拦截 http(s) 子资源**：图片、样式表都不出网（避免跟踪像素与慢加载），
 *    只渲染内联样式与 base64 图。
 *
 * 高度：加载完读 `contentHeight` 设一次，夹在 80–480dp；超出内部滚动。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlPreview(
    html: String,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val bg = MaterialTheme.colorScheme.surfaceVariant.toArgb()
    var height by remember(html) { mutableStateOf(160.dp) }

    val page = remember(html, dark) {
        wrapHtml(html, dark, textColor, bg)
    }

    AndroidView(
        factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.domStorageEnabled = false
                settings.loadsImagesAutomatically = true
                setBackgroundColor(AColor.TRANSPARENT)
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val u = request?.url?.toString().orEmpty()
                        // 只放行 data: / about:，http(s) 子资源一律空回包
                        return if (u.startsWith("http")) {
                            WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                        } else null
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        // 量三次（2026-12-03）：WebView 首次 layout 时 contentHeight 常偏小，
                        // 只量一次会出现「卡片只显示半截」。取最大值，夹在 80–480dp。
                        fun apply() {
                            val v = view ?: return
                            val px = v.contentHeight
                            if (px <= 0) return
                            val h = with(density) { (px.toDp() + 16.dp).coerceIn(120.dp, 480.dp) }
                            if (h > height) height = h
                        }
                        view?.post { apply() }
                        view?.postDelayed({ apply() }, 350L)
                        view?.postDelayed({ apply() }, 900L)
                    }
                }
                loadDataWithBaseURL(null, page, "text/html", "utf-8", null)
            }
        },
        update = { /* 内容变化时靠 key(html) 重建；这里不重复 load 以免闪烁 */ },
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(12.dp))
    )
}

/** 给模型 HTML 套一层最小样式：不溢出、表格有边、图片不超宽。 */
private fun wrapHtml(html: String, dark: Boolean, textColor: Int, bg: Int): String {
    val fg = String.format("#%06X", 0xFFFFFF and textColor)
    val background = String.format("#%06X", 0xFFFFFF and bg)
    val mode = if (dark) "dark" else "light"
    return """
<!doctype html><html><head>
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>
  html,body{margin:0;padding:0;background:$background;color:$fg;color-scheme:$mode;
    font:15px/1.55 -apple-system,"Noto Sans CJK SC","PingFang SC",sans-serif;
    word-break:break-word;overflow-wrap:anywhere;}
  body{padding:10px 12px;}
  img,video,svg{max-width:100%;height:auto;}
  table{border-collapse:collapse;max-width:100%;}
  td,th{border:1px solid rgba(128,128,128,.35);padding:4px 6px;}
  pre,code{white-space:pre-wrap;word-break:break-word;font-family:monospace;}
  a{color:#3b82f6;}
  h1{font-size:1.3em}h2{font-size:1.2em}h3{font-size:1.1em}
</style></head><body>$html</body></html>
""".trimIndent()
}
