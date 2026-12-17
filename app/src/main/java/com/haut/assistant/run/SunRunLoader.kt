package com.haut.assistant.run

import com.haut.assistant.net.NetResult
import org.json.JSONArray
import org.json.JSONObject

/**
 * 拉取校园跑学期进度：优先直接读取 querySunRunAbstractInfoV2 的
 * studentDoneRuleInfo.doneTargetTimes（服务端已算好，最准），缺汇总字段时才按页拉记录兜底。
 * 记录每页最多 20 条，避免部分学校拒绝 pageSize=50；按记录编号去重。
 */
object SunRunLoader {
    private const val PAGE_SIZE = 20
    private const val MAX_PAGES = 10

    data class Loaded(val progress: SunRunProgress?, val note: String)

    fun load(api: SdApi): Loaded {
        val root = when (val r = api.sunRunRule()) {
            is NetResult.Ok -> r.data.optJSONObject("data") ?: r.data
            is NetResult.NeedLogin -> return Loaded(null, "闪动校园登录已失效，重新登录后显示校园跑进度。")
            else -> return Loaded(null, "校园跑进度这次没拉到，稍后再试。")
        }
        val doneInfo = root.optJSONObject("studentDoneRuleInfo")
        val hasSummary = doneInfo?.has("doneTargetTimes") == true || root.has("doneTargetTimes")
        val all = JSONArray()
        if (!hasSummary) {
            val seen = HashSet<String>()
            for (page in 1..MAX_PAGES) {
                val res = api.sunRecords(page, PAGE_SIZE)
                if (res !is NetResult.Ok) break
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
        }
        return Loaded(SunRunProgress.parse(root, all), "")
    }

    fun recordsOf(json: JSONObject): JSONArray =
        json.optJSONArray("data")
            ?: json.optJSONObject("data")?.optJSONArray("list")
            ?: json.optJSONArray("list")
            ?: JSONArray()
}
