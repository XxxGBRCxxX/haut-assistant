package com.haut.assistant.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * **执行用户插件**（2026-12-02）。
 *
 * 四种 kind 的落地：
 * - `text`：把 `{{参数}}` 填好直接回文字（不碰系统）；
 * - `http`：method/url/headers/body 都支持 `{{参数}}`，回状态码 + 前 800 字；
 * - `shell`：转给内置 `shell.run`（授权规则照旧，不是绕过）；
 * - `chain`：按顺序调内置工具，每步参数里的 `{{参数}}` 先填好；**禁止调用 `my.*`**（防自递归）。
 */
object PluginTools {

    suspend fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? {
        if (!tool.startsWith("my.")) return null
        val p = PluginRegistry.find(tool)
            ?: return AgentTools.Result(false, "没有这个插件工具：" + tool + "（可能被删了）")
        if (!p.enabled) return AgentTools.Result(false, "插件「" + p.name + "」已停用，先去设置里打开")

        val map = LinkedHashMap<String, String>()
        for (k in args.keys()) map[k] = args.optString(k)
        // 常用别名：{{query}} 取 args 里的 q/text/query，省得每个插件都写三遍
        if (map["query"].isNullOrBlank()) {
            map["query"] = args.optString("q").ifBlank { args.optString("text") }.ifBlank { args.optString("query") }
        }
        val bad = ToolPlugin.validate(p)
        if (bad.isNotEmpty()) return AgentTools.Result(false, "插件配置有问题：" + bad)

        return when (p.kind) {
            ToolPlugin.Kind.TEXT -> AgentTools.Result(true, ToolPlugin.fill(p.body, map))
            ToolPlugin.Kind.SHELL -> {
                val cmd = ToolPlugin.fill(p.body, map)
                AgentTools.run(ctx, "shell.run", JSONObject().put("cmd", cmd).toString())
            }
            ToolPlugin.Kind.HTTP -> http(ctx, p, map)
            ToolPlugin.Kind.CHAIN -> chain(ctx, p, map)
            // 代码工具（2026-12-03）：写到 filesDir/py/ 再跑；没有解释器时 PyTool 会如实说明
            ToolPlugin.Kind.CODE -> PyTool.run(ctx, p.name, p.body, map)
        }
    }

    private suspend fun http(
        ctx: Context,
        p: ToolPlugin.Plugin,
        map: Map<String, String>
    ): AgentTools.Result = withContext(Dispatchers.IO) {
        val url = ToolPlugin.fill(p.url, map)
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return@withContext AgentTools.Result(false, "url 只能是 http(s)：" + url.take(80))
        }
        val bodyText = ToolPlugin.fill(p.body, map)
        val req = Request.Builder().url(url)
        for ((k, v) in p.headers) req.header(k, ToolPlugin.fill(v, map))
        val method = p.method.uppercase()
        val rb = if (method == "GET" || method == "HEAD") null
        else bodyText.toRequestBody("application/json; charset=utf-8".toMediaType())
        req.method(method, rb)
        runCatching {
            AiHttp.json().newCall(req.build()).execute().use { res ->
                val text = runCatching { res.body?.string().orEmpty() }.getOrDefault("")
                AgentTools.Result(
                    res.isSuccessful,
                    "HTTP " + res.code + "\n" + text.take(800)
                )
            }
        }.getOrElse { AgentTools.Result(false, "请求失败：" + (it.message ?: it.javaClass.simpleName)) }
    }

    private suspend fun chain(
        ctx: Context,
        p: ToolPlugin.Plugin,
        map: Map<String, String>
    ): AgentTools.Result {
        val arr = runCatching { JSONArray(p.body) }.getOrDefault(JSONArray())
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val step = arr.optJSONObject(i) ?: continue
            val tool = step.optString("tool").trim()
            if (tool.isBlank()) continue
            if (tool.startsWith("my.")) return AgentTools.Result(false, "chain 里不能再调插件工具（防自递归）：" + tool)
            val rawArgs = step.opt("args")
            val argStr = when (rawArgs) {
                is JSONObject -> ToolPlugin.fill(rawArgs.toString(), map)
                is String -> ToolPlugin.fill(rawArgs, map)
                else -> "{}"
            }
            val r = runCatching { AgentTools.run(ctx, tool, argStr) }
                .getOrElse { AgentTools.Result(false, it.message ?: "出错") }
            sb.append(i + 1).append(". ").append(tool).append(" → ").append(r.text.take(400)).append("\n")
            if (!r.ok) return AgentTools.Result(false, sb.toString().trimEnd())
        }
        return AgentTools.Result(true, sb.toString().trimEnd())
    }
}
