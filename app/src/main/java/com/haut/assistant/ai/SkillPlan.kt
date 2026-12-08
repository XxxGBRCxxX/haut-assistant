package com.haut.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * **技能库**（2026-12-02，C2）：把「一段带参数的提示词 + 该调哪些工具」存下来，下次一句话复用。
 *
 * 为什么不做「可执行插件」：Android 上没有动态加载 Kotlin 的常规路子，硬做就是一堆反射；
 * 而模型真正需要的是**稳定的做法**——「查签到：先 xxt.signList，再 xxt.signInfo，别先签」。
 * 所以技能 = 名字 + 说明 + 模板（`{{参数}}`）+ 建议工具，运行时把参数填进去交给模型执行。
 *
 * 纯逻辑，零 android 依赖。
 */
object SkillPlan {

    data class Skill(
        val name: String,
        val desc: String,
        val template: String,
        val tools: List<String> = emptyList()
    )

    const val MAX = 40
    const val MAX_TEMPLATE = 4000

    /** 编码成 JSON 数组（偏好里就放这一串）。 */
    fun encode(list: List<Skill>): String {
        val arr = JSONArray()
        for (s in list.take(MAX)) {
            arr.put(
                JSONObject().apply {
                    put("name", s.name)
                    put("desc", s.desc)
                    put("template", s.template)
                    put("tools", JSONArray(s.tools))
                }
            )
        }
        return arr.toString()
    }

    fun decode(raw: String): List<Skill> {
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Skill>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name").trim()
            if (name.isEmpty()) continue
            val tools = ArrayList<String>()
            o.optJSONArray("tools")?.let { a -> for (j in 0 until a.length()) a.optString(j).takeIf { it.isNotBlank() }?.let { tools.add(it) } }
            out.add(
                Skill(
                    name = name,
                    desc = o.optString("desc").trim(),
                    template = o.optString("template").take(MAX_TEMPLATE),
                    tools = tools
                )
            )
        }
        return out.take(MAX)
    }

    /** 同名覆盖，新的在后。 */
    fun upsert(list: List<Skill>, s: Skill): List<Skill> =
        (list.filter { it.name != s.name } + s).takeLast(MAX)

    /** 按名字找（大小写与空格不敏感）。 */
    fun find(list: List<Skill>, name: String): Skill? {
        val q = name.trim()
        return list.firstOrNull { it.name.equals(q, true) }
            ?: list.firstOrNull { it.name.contains(q, true) && q.isNotEmpty() }
    }

    /**
     * 把 `{{参数}}` 填进去；没给的参数**原样留着**（让模型知道还缺什么，而不是猜）。
     */
    fun render(s: Skill, args: Map<String, String>): String {
        var out = s.template
        for ((k, v) in args) {
            out = out.replace("{{" + k + "}}", v).replace("{{ " + k + " }}", v)
        }
        return out
    }

    /** 一行：`查签到 · 先列待签，再看要求，最后签（3 个工具）`。 */
    fun line(s: Skill): String =
        s.name + (if (s.desc.isBlank()) "" else " · " + s.desc) +
            (if (s.tools.isEmpty()) "" else "（" + s.tools.size + " 个工具）")
}
