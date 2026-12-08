package com.haut.assistant.ai

import android.content.Context
import com.haut.assistant.data.prefs.Prefs
import org.json.JSONArray
import org.json.JSONObject

/**
 * **让 AI 自己管理插件工具**（2026-12-02，用户要求「设置允许 AI 自己学习/创建工具并加载」）。
 *
 * - `tool.pluginList`：看有哪些（只读）；
 * - `tool.pluginAdd`：加/改一条（写操作 → 走确认）；**必须在设置里打开「允许 AI 创建工具」**；
 * - `tool.pluginDel`：删一条（写操作）。
 *
 * 为什么还要「允许」开关：插件能发 HTTP、能跑命令，等于把「写代码」的权力交给模型；
 * 默认关，开了之后每一次创建仍要用户点确认（Effect.WRITE）。
 */
object PluginToolApi {

    fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? = when (tool) {
        "tool.pluginList" -> list()
        "tool.pluginAdd" -> add(ctx, args)
        "tool.pluginDel" -> del(ctx, args)
        else -> null
    }

    private fun list(): AgentTools.Result {
        val all = PluginRegistry.all()
        if (all.isEmpty()) {
            return AgentTools.Result(true, "还没有自写工具。用 tool.pluginAdd 加一条，或在「设置 → 工大 AI → 工具插件」里手写。")
        }
        val sb = StringBuilder("自写工具 " + all.size + " 个：\n")
        for (p in all) {
            sb.append("- ").append(p.name).append("：").append(p.title)
            sb.append("（").append(ToolPlugin.line(p)).append("）\n")
        }
        return AgentTools.Result(true, sb.toString().trimEnd())
    }

    private fun add(ctx: Context, args: JSONObject): AgentTools.Result {
        if (!Prefs.allowAiPlugins(ctx)) {
            return AgentTools.Result(
                false,
                "设置里没打开「允许 AI 创建工具」。要开的话去：设置 → 工大 AI → 工具插件 → 允许 AI 自己创建。"
            )
        }
        val raw = args.optString("json").ifBlank { args.toString() }
        val one = ToolPlugin.decode("[" + raw.trim().removePrefix("[").removeSuffix("]") + "]").firstOrNull()
            ?: return AgentTools.Result(false, "看不懂这条插件：要 {name,title,kind,body…} 的 JSON")
        val name = ToolPlugin.normalizeName(one.name)
        if (name.isEmpty()) return AgentTools.Result(false, "名字不合法：只能小写字母数字与 . _ -，且以字母开头")
        val p = one.copy(name = name)
        val bad = ToolPlugin.validate(p)
        if (bad.isNotEmpty()) return AgentTools.Result(false, "插件没通过校验：" + bad)
        PluginRegistry.upsert(ctx, p)
        return AgentTools.Result(
            true,
            "已加/改工具 " + p.name + "（" + ToolPlugin.line(p) + "）。已经加载，下一轮就能调用。"
        )
    }

    private fun del(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = ToolPlugin.normalizeName(args.optString("name"))
        if (name.isEmpty()) return AgentTools.Result(false, "要删哪个？给 name")
        if (PluginRegistry.find(name) == null) return AgentTools.Result(false, "没有这个工具：" + name)
        PluginRegistry.remove(ctx, name)
        return AgentTools.Result(true, "已删掉工具 " + name)
    }

    fun exportJson(): String {
        val arr = JSONArray()
        for (p in PluginRegistry.all()) {
            arr.put(
                JSONObject().put("name", p.name).put("title", p.title).put("desc", p.desc)
                    .put("kind", p.kind.name.lowercase()).put("body", p.body)
                    .put("method", p.method).put("url", p.url).put("write", p.write)
                    .put("enabled", p.enabled)
            )
        }
        return arr.toString(2)
    }
}
