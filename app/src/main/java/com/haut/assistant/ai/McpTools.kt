package com.haut.assistant.ai

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * **MCP（局域网 / HTTP）**（2026-12-02，C11）。
 *
 * 用 `mcp.save{url,token?}` 配一个 HTTP 端点，然后 `mcp.list` / `mcp.call{tool,args}`。
 * 只支持 JSON-RPC over HTTP —— Android 没有常驻子进程，stdio 型 MCP 连不了，如实说。
 *
 * 安全：token 放 `CredentialVault`（Keystore），不进日志（`Redact` 会打码）。
 * 调用是**写操作**（MCP 工具可能是写），所以在工具表里标 WRITE、走确认。
 */
object McpTools {

    private const val KEY_TOKEN = "mcp_token"

    suspend fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? = withContext(Dispatchers.IO) {
        when (tool) {
            "mcp.save" -> save(ctx, args)
            "mcp.list" -> list(ctx)
            "mcp.call" -> call(ctx, args)
            else -> null
        }
    }

    private fun save(ctx: Context, args: JSONObject): AgentTools.Result {
        val url = args.optString("url").trim()
        if (!url.startsWith("http")) return AgentTools.Result(false, "要给 http(s) 地址，比如 http://192.168.1.5:3000/mcp")
        Prefs.setMcpUrl(ctx, url)
        val token = args.optString("token").trim()
        if (token.isNotEmpty()) {
            runCatching { com.haut.assistant.data.crypto.CredentialVault.save(ctx, KEY_TOKEN, token) }
        }
        return AgentTools.Result(
            true,
            "MCP 端点已存：" + url + (if (token.isNotEmpty()) "（token 已加密保存）" else "") +
                "\n用 mcp.list 看它有哪些工具。"
        )
    }

    private suspend fun list(ctx: Context): AgentTools.Result {
        val url = Prefs.mcpUrl(ctx)
        if (url.isBlank()) return AgentTools.Result(false, "还没配 MCP：mcp.save{url}")
        val resp = post(ctx, url, McpPlan.listRequest(), 1)
            ?: return AgentTools.Result(false, "连不上 MCP：" + url)
        val tools = McpPlan.parseTools(resp)
        if (tools.isEmpty()) {
            return AgentTools.Result(false, "这个端点的 tools/list 没给出工具：\n" + resp.take(300))
        }
        return AgentTools.Result(true, "MCP 有 " + tools.size + " 个工具：\n" + tools.joinToString("\n") { "· " + McpPlan.line(it) })
    }

    private suspend fun call(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = args.optString("tool").trim()
        if (name.isEmpty()) return AgentTools.Result(false, "要调哪个工具？给 tool")
        val url = Prefs.mcpUrl(ctx)
        if (url.isBlank()) return AgentTools.Result(false, "还没配 MCP：mcp.save{url}")
        val a = args.optJSONObject("args")?.toString() ?: "{}"
        val resp = post(ctx, url, McpPlan.callRequest(2, name, a), 2)
            ?: return AgentTools.Result(false, "连不上 MCP：" + url)
        val (ok, text) = McpPlan.parseCall(resp)
        return AgentTools.Result(ok, text)
    }

    private val seq = AtomicInteger(3)
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun post(ctx: Context, url: String, body: String, id: Int): String? = runCatching {
        val b = Request.Builder().url(url)
            .post(body.toRequestBody("application/json".toMediaType()))
            .header("Accept", "application/json, text/event-stream")
        val token = runCatching { com.haut.assistant.data.crypto.CredentialVault.load(ctx, KEY_TOKEN) }.getOrNull()
        if (!token.isNullOrBlank()) b.header("Authorization", "Bearer " + token)
        http.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) return null
            // 有的 MCP server 用 SSE 回包（`data: {...}`），这里取第一条 data 行
            val text = r.body?.string().orEmpty()
            val sse = text.lineSequence().firstOrNull { it.startsWith("data:") }?.removePrefix("data:")?.trim()
            sse ?: text
        }
    }.getOrNull()
}
