package com.haut.assistant.run

import com.haut.assistant.net.NetResult
import org.json.JSONArray
import org.json.JSONObject

/**
 * 拉取校园跑学期进度：规则只用每周次数，目标总次数由 [SunRunProgress.TARGET_PER_TERM] 固定；
 * 记录按页拉取并按记录编号去重，避免同一个接口忽略页码时把同一条记录重复算成多次。
 */
object SunRunLoader {
    private const val PAGE_SIZE = 50
    private const val MAX_PAGES = 4

    data class Loaded(val progress: SunRunProgress?, val note: String)

    fun load(api: SdApi): Loaded {
        val ruleBody = when (val r = api.sunRunRule()) {
            is NetResult.Ok -> r.data.optJSONObject("data") ?: r.data
            else -> null
        }
        val all = JSONArray()
        val seen = HashSet<String>()
        for (page in 1..MAX_PAGES) {
            val res = api.sunRecords(page, PAGE_SIZE)
            if (res !is NetResult.Ok) return Loaded(null, "校园跑进度这次没拉到，稍后再试。")
            val arr = recordsOf(res.data)
            var added = 0
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val key = o.optString("runRecordCode").ifBlank {
                    o.optString("id").ifBlank { o.optString("activeId").ifBlank { o.toString() } }
                }
                if (seen.add(key)) {
                    all.put(o)
                    added++
                }
            }
            if (arr.length() < PAGE_SIZE || added == 0) break
        }
        return Loaded(SunRunProgress.parse(ruleBody, all), "")
    }

    fun recordsOf(json: JSONObject): JSONArray =
        json.optJSONArray("data")
            ?: json.optJSONObject("data")?.optJSONArray("list")
            ?: json.optJSONArray("list")
            ?: JSONArray()
}
