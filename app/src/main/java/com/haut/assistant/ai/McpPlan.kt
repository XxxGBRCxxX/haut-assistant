package com.haut.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * **最小 MCP 客户端协议**（2026-12-02，C11）：JSON-RPC over HTTP。
 *
 * 只做三件事：`tools/list`、`tools/call`、以及解析结果。**不做** stdio、不做 SSE 长连接
 * （Android 上没有常驻子进程；局域网里能 HTTP 打到的 MCP server 才连）。
 *
 * 纯逻辑（构建请求 / 解析回包），网络在 `McpTools`。单测钉着回包格式。
 */
object McpPlan {

    data class Tool(val name: String, val desc: String = "")

    /** `tools/list` 请求体。 */
    fun listRequest(id: Int = 1): String = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id)
        put("method", "tools/list")
        put("params", JSONObject())
    }.toString()

    /** `tools/call` 请求体；[argsJson] 必须是对象字面量。 */
    fun callRequest(id: Int, tool: String, argsJson: String): String {
        val args = runCatching { JSONObject(argsJson.ifBlank { "{}" }) }.getOrElse { JSONObject() }
        return JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", "tools/call")
            put("params", JSONObject().apply {
                put("name", tool)
                put("arguments", args)
            })
        }.toString()
    }

    /** 解析 `tools/list`：`result.tools[]`，认不出回空表。 */
    fun parseTools(resp: String): List<Tool> {
        val root = runCatching { JSONObject(resp) }.getOrNull() ?: return emptyList()
        root.optJSONObject("error")?.let { return emptyList() }
        val tools = root.optJSONObject("result")?.optJSONArray("tools") ?: return emptyList()
        val out = ArrayList<Tool>()
        for (i in 0 until tools.length()) {
            val o = tools.optJSONObject(i) ?: continue
            val n = o.optString("name").trim()
            if (n.isEmpty()) continue
            out.add(Tool(n, o.optString("description").trim()))
        }
        return out
    }

    /** 解析 `tools/call`：拼 `content[].text`；`isError` 为真也照实回。 */
    fun parseCall(resp: String): Pair<Boolean, String> {
        val root = runCatching { JSONObject(resp) }.getOrNull()
            ?: return false to "回包不是 JSON：\n" + resp.take(300)
        root.optJSONObject("error")?.let { e ->
            return false to "MCP 报错：" + e.optString("message").ifBlank { e.toString() }
        }
        val result = root.optJSONObject("result") ?: return false to "没有 result：\n" + resp.take(300)
        val isError = result.optBoolean("isError", false)
        val sb = StringBuilder()
        val arr: JSONArray? = result.optJSONArray("content")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val t = o.optString("text")
                if (t.isNotBlank()) sb.append(t).append("\n")
                else if (o.has("type")) sb.append("[").append(o.optString("type")).append("]\n")
            }
        }
        if (sb.isBlank()) sb.append(result.toString().take(600))
        return (!isError) to sb.toString().trim()
    }

    /** 一行：`查天气 · 查某地天气`。 */
    fun line(t: Tool): String = t.name + (if (t.desc.isBlank()) "" else " · " + t.desc.take(40))
}
