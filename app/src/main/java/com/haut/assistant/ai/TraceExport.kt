package com.haut.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * **轨迹导出**（2026-12-02，E2）：把一条回答的执行轨迹（思考/工具/结果/节点）导成 JSON 或 Markdown。
 *
 * 用途：出问题时把「它到底走了哪几步」发出来，比截图清楚；也方便把一次成功的做法记下来。
 * 纯逻辑，零 android 依赖。
 */
object TraceExport {

    /** JSON：`{exportedAt, steps:[{kind,text}]}`。 */
    fun json(steps: List<AgentTrace.Step>): String {
        val arr = JSONArray()
        for (s in steps) {
            arr.put(JSONObject().apply { put("kind", s.kind.name); put("text", Redact.text(s.text)) })
        }
        return JSONObject().apply {
            put("exportedAt", System.currentTimeMillis())
            put("steps", arr)
        }.toString(2)
    }

    /** Markdown：每条一行 `- [TOOL] …`。 */
    fun markdown(steps: List<AgentTrace.Step>): String {
        if (steps.isEmpty()) return "（没有轨迹）"
        return steps.joinToString("\n") { "- [" + it.kind.name + "] " + Redact.text(it.text).replace("\n", " ") }
    }

    /** 导出文件名。 */
    fun fileName(): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT)
            .format(java.util.Date())
        return "轨迹-" + stamp + ".json"
    }
}
