package com.haut.assistant.platform

import android.content.Context
import android.webkit.JavascriptInterface
import com.haut.assistant.campus.UnipusCourseId
import com.haut.assistant.data.prefs.SecureStore

/**
 * 在内嵌页里**自动捡** U校园 的课程资源 ID（2026-12-14）。
 *
 * ## 为什么要在 WebView 里挂钩子
 *
 * U校园 没有「列出我全部课程」的接口（`getMyCourseList` 对学生回 `permission denied`，
 * 2026-12-14 实测），课程列表只能拿一门课的 `courseResourceId` 去问。而用户进课程时
 * 页面自己会发 `{"courseResourceId":…}` 到 `ucloud` —— 这串 ID 就在流量里，
 * 让用户从地址栏手抄是没必要的手工活，所以：
 *
 * 1. `onPageFinished` 里先看**地址**（[UnipusCourseId.fromUrl]）；
 * 2. 再注入 [HOOK_JS]，把 `XMLHttpRequest.send` 与 `fetch` 的**请求体**扫一遍，
 *    命中就通过 [Bridge] 回传，落进加密偏好（同一个键 [UnipusApi.KEY_RESOURCE]）。
 *
 * ## 边界（写死在这里，别顺手放宽）
 *
 * - **只挂在 `unipus.cn` 的页面上**（[wanted]）：别的平台（学习通、iTEST、学堂在线）
 *   页面不需要这个钩子，挂了只会多一份可被页面脚本调用的接口。
 * - 钩子**只读不改**：不改请求、不加头、不重放，扫完就把参数原样交给原来的函数。
 * - 任何异常都吞掉并返回原行为 —— 页面坏在钩子上是最不能接受的失败方式。
 * - 认不出 ID 就什么都不做（[UnipusCourseId] 只认纯数字，不猜）。
 */
object UnipusCapture {

    /** 页面里挂的全局对象名（`window.hautCid.onRequest(...)`）。 */
    const val JS_NAME = "hautCid"

    /**
     * 这一页要不要挂钩子：只看 `unipus.cn` 及其子域。
     *
     * 传进来的 host 是 WebView 当前页的 host；空串一律不挂。
     */
    fun wanted(host: String): Boolean {
        val h = host.trim().lowercase()
        if (h.isEmpty()) return false
        return h == "unipus.cn" || h.endsWith(".unipus.cn")
    }

    /** 页面脚本 → 原生：把「可能带 ID 的文本」递进来，原生自己认。 */
    class Bridge(ctx: Context) {
        private val app = ctx.applicationContext

        @JavascriptInterface
        fun onRequest(text: String?) {
            if (text.isNullOrBlank()) return
            val id = UnipusCourseId.fromText(text)
            if (id.isNotEmpty()) SecureStore.putCookie(app, UnipusApi.KEY_RESOURCE, id)
        }
    }

    /**
     * 注入的钩子脚本：包住 `XMLHttpRequest.open/send` 与 `fetch`，
     * 只把「URL + 请求体」拼成一段文本递给原生，**不改任何参数**。
     */
    val HOOK_JS: String = """
        (function(){
          try {
            if (window.__hautCidHooked) return;
            window.__hautCidHooked = true;
            function send(t){
              try {
                if (!t) return;
                if (t.indexOf('courseResourceId') < 0) return;
                if (window.$JS_NAME && window.$JS_NAME.onRequest) window.$JS_NAME.onRequest('' + t);
              } catch (e) {}
            }
            var op = XMLHttpRequest.prototype.open;
            var se = XMLHttpRequest.prototype.send;
            XMLHttpRequest.prototype.open = function(m, u){
              try { this.__hautUrl = '' + u; } catch (e) {}
              return op.apply(this, arguments);
            };
            XMLHttpRequest.prototype.send = function(b){
              try {
                var body = (typeof b === 'string') ? b : '';
                send((this.__hautUrl || '') + ' ' + body);
              } catch (e) {}
              return se.apply(this, arguments);
            };
            if (window.fetch) {
              var f = window.fetch;
              window.fetch = function(input, init){
                try {
                  var u = (input && input.url) ? input.url : ('' + input);
                  var body = (init && (typeof init.body === 'string')) ? init.body : '';
                  send(u + ' ' + body);
                } catch (e) {}
                return f.apply(this, arguments);
              };
            }
          } catch (e) {}
        })();
    """.trimIndent()
}
