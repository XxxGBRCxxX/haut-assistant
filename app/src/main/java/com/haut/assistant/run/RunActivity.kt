package com.haut.assistant.run

import org.json.JSONArray
import org.json.JSONObject

/**
 * 一次「活动跑」。
 *
 * ## 接口是哪条、怎么找到的
 * `POST /run-front/activity/activityList`。2026-10-27 用真会话探了 23 个候选路径
 * （`_work/haut-activity-probe.js`），只有这一条和 `/activity/list` 不是 404：
 * - `/activity/activityList` → `{"code":0,"message":"成功","data":{"activityList":[…]}}`
 * - `/activity/list` → `{"data":{"title":"免广告活动"}}` —— **这是免广告活动，不是活动跑**，别混用
 *
 * 本校当天那个 `activityList` 是**空表**，所以每个活动的字段名没有实样可对；
 * 这里按开跑接口（`startSunRun_v2` 的 `activityCode`）与 EasyRun 的命名习惯**宽容地读**，
 * 读不出来的一律留空、不编造一句话：
 * - 活动码只认 `activityCode` / `activityId` / `code`，三个都没有就**丢掉这条**
 *   （没有活动码的活动选了也提交不了）；
 * - 状态码只原样写「活动状态码 N」，不猜「进行中 / 已结束」。
 */
data class RunActivity(
    /** 选它以后要交给 `startSunRun_v2` 的 `activityCode` */
    val code: String,
    val name: String,
    /** 起止时间拼好的一句话；服务端没给就空串 */
    val timeText: String,
    /** 「目标 2000 米」这种；没给就空串 */
    val distanceText: String,
    /** 「活动状态码 1」这种；没给就空串 */
    val stateText: String
)

/**
 * 把回包里的每个活动对象翻成 [RunActivity]。
 *
 * 空表 / null / 不是对象的元素一律跳过 —— 什么都不返回，也不假装有一个活动。
 */
fun parseActivities(arr: JSONArray?): List<RunActivity> {
    if (arr == null) return emptyList()
    val out = ArrayList<RunActivity>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val code = o.optString("activityCode")
            .ifBlank { o.optString("activityId") }
            .ifBlank { o.optString("code") }
        if (code.isBlank()) continue
        val name = o.optString("activityName")
            .ifBlank { o.optString("name") }
            .ifBlank { o.optString("title") }
            .ifBlank { code }
        val start = o.optString("startTime").ifBlank { o.optString("beginTime") }
        val end = o.optString("endTime").ifBlank { o.optString("finishTime") }
        val timeText = when {
            start.isBlank() && end.isBlank() -> ""
            end.isBlank() -> "从 " + start
            start.isBlank() -> "到 " + end
            else -> start + " ~ " + end
        }
        val dist = o.optInt("targetDistance", o.optInt("activityDistance", 0))
        val distanceText = if (dist > 0) "目标 " + dist + " 米" else ""
        val st = o.optInt("status", -1)
        val stateText = if (st >= 0) "活动状态码 " + st else ""
        out.add(RunActivity(code, name, timeText, distanceText, stateText))
    }
    return out
}

/**
 * 从回包里取出活动数组。三种形态都认（`data` 直接是数组 / `data.activityList` / `data.list`），
 * 都取不到就回 null，由调用方如实说「列表是空的」。
 */
fun activityArrayOf(json: JSONObject?): JSONArray? {
    if (json == null) return null
    json.optJSONArray("data")?.let { return it }
    val d = json.optJSONObject("data")
    d?.optJSONArray("activityList")?.let { return it }
    d?.optJSONArray("list")?.let { return it }
    return json.optJSONArray("activityList")
}

/** 一行文字的拼法：名字 + 时间 + 目标 + 状态，空的那几段不占位。 */
fun activityLine(a: RunActivity): String {
    val parts = ArrayList<String>()
    parts.add(a.name)
    if (a.timeText.isNotBlank()) parts.add(a.timeText)
    if (a.distanceText.isNotBlank()) parts.add(a.distanceText)
    if (a.stateText.isNotBlank()) parts.add(a.stateText)
    return parts.joinToString(" · ")
}
