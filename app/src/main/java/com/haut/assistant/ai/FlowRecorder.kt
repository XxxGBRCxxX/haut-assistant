package com.haut.assistant.ai

import org.json.JSONObject

/**
 * **操作录制**（2026-12-02，D14）：把这一串 `phone.*` / `app.open` 自动记成一条流程。
 *
 * 为什么不在工具层里录：工具的返回值很多是「做不到」的说明，只有调用方知道**这次成没成**。
 * 所以录制挂在界面的调用点（成功才记），`flow.recordStop` 再把它存成 `flow.*` 能跑的格式。
 *
 * 只记「动作与目标」，不记屏幕文字（避免把聊天内容塞进流程里）。
 */
object FlowRecorder {

    @Volatile
    var recording: Boolean = false
        private set

    private val buffer = java.util.concurrent.CopyOnWriteArrayList<String>()

    const val MAX = 40

    fun start() {
        buffer.clear()
        recording = true
    }

    fun stop(): List<String> {
        recording = false
        return buffer.toList()
    }

    fun status(): String =
        (if (recording) "正在录" else "没在录") + "，已记 " + buffer.size + " 步" +
            (if (buffer.isEmpty()) "" else "：\n" + buffer.joinToString("\n") { "· " + it })

    /** 成功的一次调用要不要记；要记就返回一句人话。 */
    fun describe(tool: String, argsJson: String): String? {
        val a = runCatching { JSONObject(argsJson) }.getOrNull()
        fun s(k: String) = a?.optString(k)?.trim().orEmpty()
        return when (tool) {
            "phone.tap" -> {
                val t = s("text").ifBlank { s("desc") }
                if (t.isBlank()) null else "点「" + t + "」"
            }
            "phone.longpress" -> s("text").takeIf { it.isNotBlank() }?.let { "长按「" + it + "」" }
            "phone.type" -> if (s("text").isBlank()) null else "输入文字"
            "phone.swipe" -> "滑动（" + s("dir").ifBlank { "方向未知" } + "）"
            "phone.back" -> "返回"
            "phone.scroll" -> "滚动（" + s("dir").ifBlank { "down" } + "）"
            "phone.open" -> "打开「" + s("app").ifBlank { s("pkg") } + "」".takeIf { s("app").isNotBlank() || s("pkg").isNotBlank() }
            "phone.deeplink" -> "打开链接 " + s("url").take(40)
            "app.open" -> "打开「" + s("name").ifBlank { s("pkg") } + "」".takeIf { s("name").isNotBlank() || s("pkg").isNotBlank() }
            else -> null
        }
    }

    /** 调用方在工具成功后调。 */
    fun record(tool: String, argsJson: String) {
        if (!recording) return
        val d = describe(tool, argsJson) ?: return
        if (buffer.size >= MAX) return
        buffer.add(d)
    }
}
