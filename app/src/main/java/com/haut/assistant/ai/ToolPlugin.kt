package com.haut.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * **可动态加载的工具插件**（2026-12-02，用户要求「像 Minecraft mod 一样可自行增删改」）。
 *
 * Android 上没法在运行时加载 Kotlin 字节码（没有常规的 dex 热加载路子），所以插件不是"编译好的类"，
 * 而是**声明式配方**：一份 JSON 描述「这个工具叫什么、参数是什么、实际干什么」。支持四种做法：
 *
 * - `text`：不碰系统，返回一段模板文字（可用来固化话术/公式）；
 * - `http`：发一个请求（method/url/headers/body 都能写 `{{参数}}`）；
 * - `shell`：跑一条命令（与 `shell.run` 同一套，权限/授权照旧）；
 * - `chain`：按顺序调**已有工具**（`[{tool,args}]`，参数里可写 `{{参数}}`）。
 *
 * 名字统一加前缀 `my.`（避免和内置工具撞名、也一眼看出是用户自己加的）。
 * 纯逻辑，零 android 依赖，单测钉着校验与模板替换。
 */
object ToolPlugin {

    /**
     * 插件的四+一种做法：
     * TEXT / HTTP / SHELL / CHAIN，以及 2026-12-03 用户要求加的 **CODE（Python）**。
     *
     * CODE 的语义：`body` 是一段 Python；调用时把它写到应用私有目录 `py/<名字>.py`，
     * 有解释器就跑、没有就**如实说没有**（Android 不自带 Python，见 `PyTool`）。
     */
    enum class Kind { TEXT, HTTP, SHELL, CHAIN, CODE }

    data class Plugin(
        val name: String,
        val title: String,
        val desc: String = "",
        val kind: Kind = Kind.TEXT,
        /** text：模板；http/shell：body 或命令；chain：JSON 数组串。 */
        val body: String = "",
        /** http 用。 */
        val method: String = "GET",
        val url: String = "",
        val headers: Map<String, String> = emptyMap(),
        /** 会改动系统（默认 true —— 宁可多确认一次）。 */
        val write: Boolean = true,
        val enabled: Boolean = true
    )

    const val MAX = 30
    const val MAX_BODY = 8000
    private val NAME_RE = Regex("^[a-z][a-z0-9_.-]{1,30}$")

    /** 统一加前缀，且只允许小写字母数字与 `._-`。 */
    fun normalizeName(raw: String): String {
        val n = raw.trim().lowercase().removePrefix("my.")
            .replace(" ", "_").filter { it.isLetterOrDigit() || it == '_' || it == '.' || it == '-' }
        if (n.isEmpty()) return ""
        return if (NAME_RE.matches(n)) "my." + n else ""
    }

    fun fullName(p: Plugin): String = p.name

    /** 校验：返回空串表示通过。 */
    fun validate(p: Plugin): String {
        if (!p.name.startsWith("my.")) return "名字要以 my. 开头（先过 normalizeName）"
        if (p.title.isBlank()) return "标题不能空"
        if (p.body.length > MAX_BODY) return "内容太长（上限 " + MAX_BODY + " 字）"
        when (p.kind) {
            Kind.HTTP -> if (p.url.isBlank()) return "http 工具要写 url"
            Kind.SHELL -> if (p.body.isBlank()) return "shell 工具要写命令"
            Kind.CHAIN -> {
                val arr = runCatching { JSONArray(p.body) }.getOrNull() ?: return "chain 的 body 要是一个 JSON 数组"
                if (arr.length() == 0) return "chain 至少要一步"
                if (arr.length() > 12) return "chain 最多 12 步"
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: return "chain 第 " + (i + 1) + " 步不是对象"
                    if (o.optString("tool").isBlank()) return "chain 第 " + (i + 1) + " 步没有 tool"
                }
            }
            Kind.TEXT -> if (p.body.isBlank()) return "text 工具要写内容"
            Kind.CODE -> if (p.body.isBlank()) return "代码工具要写 Python 代码"
        }
        return ""
    }

    /** `{{key}}` 替换；缺失的参数原样留着（让人一眼看出缺什么，而不是悄悄变空）。 */
    fun fill(template: String, args: Map<String, String>): String {
        var out = template
        for ((k, v) in args) out = out.replace("{{" + k + "}}", v)
        return out
    }

    fun encode(list: List<Plugin>): String {
        val arr = JSONArray()
        for (p in list.take(MAX)) {
            arr.put(
                JSONObject().apply {
                    put("name", p.name)
                    put("title", p.title)
                    put("desc", p.desc)
                    put("kind", p.kind.name.lowercase())
                    put("body", p.body)
                    put("method", p.method)
                    put("url", p.url)
                    put("write", p.write)
                    put("enabled", p.enabled)
                    val h = JSONObject()
                    for ((k, v) in p.headers) h.put(k, v)
                    put("headers", h)
                }
            )
        }
        return arr.toString()
    }

    fun decode(raw: String): List<Plugin> {
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Plugin>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name").trim()
            if (name.isEmpty()) continue
            val kind = runCatching { Kind.valueOf(o.optString("kind", "text").uppercase()) }
                .getOrDefault(Kind.TEXT)
            val h = LinkedHashMap<String, String>()
            o.optJSONObject("headers")?.let { ho ->
                for (k in ho.keys()) h[k] = ho.optString(k)
            }
            out.add(
                Plugin(
                    name = name,
                    title = o.optString("title", name),
                    desc = o.optString("desc"),
                    kind = kind,
                    body = o.optString("body").take(MAX_BODY),
                    method = o.optString("method", "GET").uppercase(),
                    url = o.optString("url"),
                    headers = h,
                    write = o.optBoolean("write", true),
                    enabled = o.optBoolean("enabled", true)
                )
            )
        }
        return out
    }

    /** 给界面用的一行说明。 */
    fun line(p: Plugin): String {
        val kind = when (p.kind) {
            Kind.TEXT -> "文本"
            Kind.HTTP -> "HTTP " + p.method
            Kind.SHELL -> "命令"
            Kind.CHAIN -> "串联"
            Kind.CODE -> "Python"
        }
        return kind + " · " + (if (p.write) "会改动" else "只读") + (if (p.enabled) "" else " · 已停用")
    }
}
