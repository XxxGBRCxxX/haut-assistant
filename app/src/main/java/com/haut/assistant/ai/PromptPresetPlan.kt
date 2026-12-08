package com.haut.assistant.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * **提示词预设**（2026-12-02，E7 的轻量版）：把几段常用的「额外规则」存起来，
 * 一次只启用一条（`active`），注入到每轮提示词末尾。
 *
 * 为什么不做真正的 A/B 对比：那要同一问题跑两遍模型，既慢又费服务端；
 * 用户真正要的是「我有三套说话方式，切一下」—— 这个成本低、可预期。
 *
 * 纯逻辑，零 android 依赖。
 */
object PromptPresetPlan {

    data class Preset(val name: String, val text: String)

    const val MAX = 20

    fun encode(list: List<Preset>): String {
        val arr = JSONArray()
        for (p in list.take(MAX)) arr.put(JSONObject().apply {
            put("name", p.name)
            put("text", p.text)
        })
        return arr.toString()
    }

    fun decode(raw: String): List<Preset> {
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Preset>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val n = o.optString("name").trim()
            if (n.isEmpty()) continue
            out.add(Preset(n, o.optString("text").take(1000)))
        }
        return out.take(MAX)
    }

    fun upsert(list: List<Preset>, p: Preset): List<Preset> =
        (list.filter { it.name != p.name } + p).takeLast(MAX)

    fun find(list: List<Preset>, name: String): Preset? =
        list.firstOrNull { it.name.equals(name.trim(), true) }

    /** 一行：`简洁 · 只答要点，不展开（启用中）`。 */
    fun line(p: Preset, active: Boolean): String =
        p.name + " · " + p.text.replace("\n", " ").take(30) + (if (active) "（启用中）" else "")
}
