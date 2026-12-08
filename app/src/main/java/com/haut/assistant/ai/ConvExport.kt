package com.haut.assistant.ai

/**
 * **会话导出**（2026-12-02，A6）。
 *
 * 导出的是「本机记录」那一条会话的消息（`ConvStore.Msg`），不依赖云端能不能读。
 * 两种格式：Markdown（给人看/贴文档）与 JSON（给排查/备份）。
 *
 * 纯逻辑，零 android 依赖。
 */
object ConvExport {

    /**
     * Markdown：标题 + 每条一行「**你**：… / **AI**：…」。
     *
     * 工具轨迹**默认不导出**（那是内部噪音）；`withTrace=true` 时附在回答下面，缩进引用。
     */
    fun markdown(msgs: List<ConvStore.Msg>, title: String, withTrace: Boolean = false): String {
        val sb = StringBuilder()
        sb.append("# ").append(title.ifBlank { "工大 AI 会话" }).append("\n\n")
        for (m in msgs) {
            val who = if (m.who == "你") "你" else "AI"
            sb.append("**").append(who).append("**：").append(m.text.replace("\n", "\n> ")).append("\n\n")
            if (withTrace && m.trace.isNotBlank()) {
                for (line in m.trace.split("\u0003")) {
                    val i = line.indexOf('|')
                    val body = if (i > 0) line.substring(i + 1) else line
                    if (body.isNotBlank()) sb.append("> · ").append(body).append("\n")
                }
                sb.append("\n")
            }
        }
        return sb.toString().trim()
    }

    /** JSON：`{title, exportedAt, messages:[{who,text,trace?}]}`。 */
    fun json(msgs: List<ConvStore.Msg>, title: String, withTrace: Boolean = false): String {
        val arr = org.json.JSONArray()
        for (m in msgs) {
            val o = org.json.JSONObject()
            o.put("who", m.who)
            o.put("text", m.text)
            if (withTrace && m.trace.isNotBlank()) o.put("trace", m.trace)
            arr.put(o)
        }
        val root = org.json.JSONObject()
        root.put("title", title.ifBlank { "工大 AI 会话" })
        root.put("exportedAt", System.currentTimeMillis())
        root.put("messages", arr)
        return root.toString(2)
    }

    /** 导出文件名：`会话-20261202-1010.md`（去危险字符，空标题给默认名）。 */
    fun fileName(title: String, ext: String = "md"): String {
        val t = title.trim().map { if (it in "\\/:*?\"<>|" || it.code < 0x20) '_' else it }.joinToString("").take(24)
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT)
            .format(java.util.Date())
        return "会话-" + (t.ifBlank { stamp }) + "." + ext
    }
}
