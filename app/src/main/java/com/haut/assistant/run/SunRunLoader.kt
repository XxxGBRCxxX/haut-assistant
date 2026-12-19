package com.haut.assistant.run

import com.haut.assistant.net.NetResult
import org.json.JSONArray
import org.json.JSONObject

/**
 * 拉取校园跑学期进度：服务端汇总给目标/周要求，完成次数以本人「计入成绩」的记录为准，
 * 同时兼容历史版本只有汇总、没有记录列表的情况。记录每页最多 20 条，
 * 避免部分学校拒绝 pageSize=50；按记录编号去重。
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
        val summary = SunRunProgress.summaryDone(root)
        val all = JSONArray()
        val seen = HashSet<String>()
        var pagesOk = 0
        var failure: NetResult<*>? = null
        // 不管汇总有没有值，都自己拉计入记录：汇总偶尔是旧值/0，不能直接信。
        for (page in 1..MAX_PAGES) {
            val res = api.sunRecords(page, PAGE_SIZE)
            if (res !is NetResult.Ok) {
                failure = res
                break
            }
            val arr = recordsOf(res.data)
            pagesOk++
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
        val progress = SunRunProgress.parse(root, all)
        val counted = SunRunProgress.counted(all)
        val failText = failure?.let { f ->
            when (f) {
                is NetResult.NeedLogin -> f.message("闪动校园登录已失效，重新登录后显示校园跑进度。")
                else -> "跑步记录没拉到：" + f.message("请稍后再试")
            }
        }.orEmpty()
        // 第一页就失败、又没有可用汇总：不冒充 0 次；有计入记录时即使后面页失败也给部分结果。
        if (pagesOk == 0 && (summary ?: 0) <= 0) {
            return Loaded(null, failText.ifBlank { "校园跑进度这次没拉到，稍后再试。" })
        }
        val note = when {
            failText.isBlank() -> ""
            counted > 0 -> failText + "（已按取到的 $counted 条计入记录统计）"
            else -> failText
        }
        return Loaded(progress, note)
    }

    fun recordsOf(json: JSONObject): JSONArray =
        json.optJSONArray("data")
            ?: json.optJSONObject("data")?.optJSONArray("list")
            ?: json.optJSONArray("list")
            ?: JSONArray()
}
