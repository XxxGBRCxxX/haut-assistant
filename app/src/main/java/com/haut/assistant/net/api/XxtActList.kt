package com.haut.assistant.net.api

import org.json.JSONObject

/**
 * 「这个活动列表回包里到底有几条活动」——**纯逻辑**（2026-11-11）。
 *
 * ## 为什么要单独一层
 * 学习通两个活动列表接口的回包结构不一样：
 * - ① `/v2/apis/active/student/activelist` → `{"data":{"activeList":[...]}}`
 * - ② `/ppt/activeAPI/taskactivelist` → 常见的几种：`{"data":{"list":[...]}}`、
 *   `{"data":[...]}`、`{"activeList":[...]}`
 *
 * 而「换不换备用接口」的判据必须是「**有没有拿到活动**」，不能是「HTTP 是不是 200」——
 * 两条路都可能回一个结构完整但列表为空的 JSON，那时继续用它，界面上就是「一条活动都没有」，
 * 谁也看不出是接口变了还是真的没活动。
 *
 * 所以这里只做一件事：**把各种形态数成个数**。数不出来（结构不认识）回 0，
 * 由调用方把「认不出」与「确实没活动」一起当成「这条接口没给出东西」。
 */
object XxtActList {

    /** 回包里活动的条数；结构认不出回 0。 */
    fun countOf(root: JSONObject?): Int {
        val arr = arrayOf(root) ?: return 0
        val j = arr[0] ?: return 0

        // 逐个候选位置试：data.activeList / data.list / data（数组）/ activeList / list
        dataArray(j)?.let { return it.length() }
        j.optJSONArray("activeList")?.let { return it.length() }
        j.optJSONArray("list")?.let { return it.length() }
        return 0
    }

    /** 空不空（结构认不出也算空 —— 调用方据此去试下一条路）。 */
    fun isEmpty(root: JSONObject?): Boolean = countOf(root) == 0

    /** 从 `data` 里取数组：`data` 本身是数组、或 `data.activeList` / `data.list`。 */
    private fun dataArray(root: JSONObject): org.json.JSONArray? {
        root.optJSONArray("data")?.let { return it }
        val data = root.optJSONObject("data") ?: return null
        data.optJSONArray("activeList")?.let { return it }
        data.optJSONArray("list")?.let { return it }
        return null
    }

    /**
     * 给界面/日志的一句话（用来解释「为什么这次没活动」）。
     */
    fun describe(root: JSONObject?): String = when {
        root == null -> "回包是空的"
        countOf(root) > 0 -> "拿到 " + countOf(root) + " 条活动"
        else -> "回包结构里没有活动列表（接口可能变了）"
    }
}
