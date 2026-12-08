package com.haut.assistant.net

/**
 * **把一条网络日志变成可复现的 cURL**（2026-12-02，E4）。
 *
 * 排查「为什么失败」时，截图和文字都不如一条能直接粘到终端里再打一次的请求。
 * 这里**只生成命令、不重发**：重发会绕开应用的登录态与参数校验，容易打乱服务端状态。
 *
 * 敏感头（Cookie / Authorization / token）**不导出**，改成注释提醒 —— 日志本身也不该成为泄密面。
 */
object NetReplay {

    private val SENSITIVE = listOf("cookie", "authorization", "token", "x-token", "sign")

    /** 生成一段 cURL（多行，带注释）。 */
    fun curl(e: NetLog.Entry): String {
        val sb = StringBuilder()
        sb.append("# ").append(e.via).append(" · ").append(e.timeText)
            .append(" · 状态 ").append(if (e.status > 0) e.status else "ERR")
            .append(" · ").append(e.ms).append("ms\n")
        sb.append("curl -X ").append(e.method.uppercase()).append(" '").append(e.url.replace("'", "'\\''")).append("'")
        for ((k, v) in e.reqHeaders) {
            if (SENSITIVE.any { k.equals(it, true) }) {
                sb.append(" \\\n  -H '").append(k).append(": <省略：含凭据，日志不导出>'")
            } else {
                sb.append(" \\\n  -H '").append(k).append(": ").append(v.replace("'", "'\\''")).append("'")
            }
        }
        if (e.reqBody.isNotBlank()) {
            val ct = e.reqHeaders.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value ?: ""
            val body = e.reqBody.replace("'", "'\\''")
            sb.append(" \\\n  ").append(if (ct.contains("json")) "--data-raw '" else "--data '")
                .append(body).append("'")
        }
        return sb.toString()
    }

    /** 一句提示：`复制了 cURL（凭据已省略）`。 */
    fun hint(): String = "已复制 cURL（Cookie/token 已省略，需要的话自己补）"
}
