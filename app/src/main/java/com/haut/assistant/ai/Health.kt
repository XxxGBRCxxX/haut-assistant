package com.haut.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * **模型服务健康检查**（2026-12-02，E5）。
 *
 * 只回答三件用户真关心的事：**连不连得上、多少毫秒、HTTP 几**。
 * 不猜模型名、不猜窗口大小 —— 那些要服务端自己报，本 app 拿不到就如实说拿不到。
 */
object Health {

    data class Report(val ok: Boolean, val ms: Long, val code: Int, val text: String)

    /** 探一下 AI 服务的根地址（不发送任何用户内容）。 */
    suspend fun check(host: String): Report = withContext(Dispatchers.IO) {
        val h = host.trim().ifBlank { "https://chat.haut.edu.cn" }
        val t0 = System.currentTimeMillis()
        val r = runCatching {
            val c = (URL(h).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "haut-assistant/health")
            }
            val code = c.responseCode
            c.disconnect()
            code
        }
        val ms = System.currentTimeMillis() - t0
        r.fold(
            onSuccess = { code ->
                val ok = code in 200..499
                Report(
                    ok, ms, code,
                    if (ok) "服务有响应：HTTP " + code + " · " + ms + " ms"
                    else "服务回了 HTTP " + code + "（" + ms + " ms），可能被网关拦了"
                )
            },
            onFailure = { e ->
                Report(
                    false, ms, 0,
                    "连不上：" + (e.message ?: e.javaClass.simpleName) + "（" + ms + " ms）。" +
                        "检查服务地址、网络，或本地模型是否在跑。"
                )
            }
        )
    }
}
