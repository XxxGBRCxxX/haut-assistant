package com.haut.assistant.net.api

import org.json.JSONArray
import org.json.JSONObject

/**
 * 正方教务 JSON 的宽松读法。
 *
 * ## 为什么需要这一层
 * 正方的同一个接口在不同小版本里字段名会变（`cdmc` / `cdmcShow`、`zhcj` / `cj` / `zcj`），
 * 而且**同一个字段有时是字符串、有时是数字、有时直接是 null**。
 * 如果直接 `json.getString("cdmc")`，遇到 null 会抛 JSONException 把整页成绩拖崩。
 *
 * 所以规矩是：
 *   · 一律走 [str]，**按候选键逐个试，试到第一个非空就停**；
 *   · 全都没有就回 `""`，绝不抛异常，也绝不拿别的字段凑数；
 *   · 「空字符串」和「没有这个字段」在这一层**不区分** —— 界面上两者都是「不显示」，
 *     真正需要区分「查到了但没有」和「压根没查到」的地方（比如成绩单是否为空）
 *     应该去判断数组长度，而不是判断某个字段。
 */
object ZfJson {

    /** 按键试读字符串；是数字/布尔也能读出来 */
    fun str(o: JSONObject?, vararg keys: String): String {
        if (o == null) return ""
        for (k in keys) {
            if (!o.has(k)) continue
            val v = o.opt(k) ?: continue
            if (v == JSONObject.NULL) continue
            val s = when (v) {
                is String -> v
                // 数字统一走 Number：**不能只判 Double 和 Int**。
                // Android 自带的 org.json 把小数读成 Double，而 JVM 上常用的
                // org.json 参考实现返回的是 BigDecimal —— 只判 Double 会让
                // 「3.0 学分」这类字段在单测里读成空串，而真机上却是好的，
                // 那种「测试挂、真机好」的分歧最容易把人带进沟里。
                is Number -> numberText(v)
                is Boolean -> v.toString()
                else -> ""
            }
            if (s.isNotBlank() && s != "null") return s.trim()
        }
        return ""
    }

    /**
     * 数字转文本：**整数不留小数尾巴，真小数原样保留**。
     *
     * 教务的学分有时回 `3`、有时回 `3.0`、有时回 `3.00`，三种在界面上都该显示
     * 「3 学分」；而 `2.5` 必须还是 `2.5`（学分 2.5 是真实存在的）。
     * 用 [java.math.BigDecimal] 的 `stripTrailingZeros` 而不是 `Double.toString()`，
     * 后者会把 `2.50` 写成 `2.5`（这一步是对的）却也会把大整数写成科学计数法。
     */
    private fun numberText(v: Number): String {
        val d = v.toDouble()
        if (d.isFinite() && d == Math.floor(d) && Math.abs(d) < 1e15) {
            return v.toLong().toString()
        }
        return runCatching {
            java.math.BigDecimal(v.toString()).stripTrailingZeros().toPlainString()
        }.getOrElse { v.toString() }
    }

    /** 键存在但值是空串也算「没找到」，用于需要知道「到底有没有」的场景 */
    fun hasAny(o: JSONObject?, vararg keys: String): Boolean =
        keys.any { o != null && o.has(it) && o.opt(it) != JSONObject.NULL }

    fun int(o: JSONObject?, vararg keys: String): Int {
        val s = str(o, *keys)
        return s.toDoubleOrNull()?.toInt() ?: 0
    }

    fun dbl(o: JSONObject?, vararg keys: String): Double? = str(o, *keys).toDoubleOrNull()

    /** 取一个数组字段；不是数组时回空数组 */
    fun arr(o: JSONObject?, vararg keys: String): JSONArray {
        if (o == null) return JSONArray()
        for (k in keys) {
            val v = o.opt(k)
            if (v is JSONArray) return v
        }
        return JSONArray()
    }

    /** 取一个对象字段 */
    fun obj(o: JSONObject?, vararg keys: String): JSONObject? {
        if (o == null) return null
        for (k in keys) {
            val v = o.opt(k)
            if (v is JSONObject) return v
        }
        return null
    }

    /** JSONArray → List<JSONObject>，非对象的项直接跳过 */
    fun rows(a: JSONArray?): List<JSONObject> {
        if (a == null) return emptyList()
        val out = ArrayList<JSONObject>(a.length())
        for (i in 0 until a.length()) {
            a.optJSONObject(i)?.let { out.add(it) }
        }
        return out
    }

    /** 把一个 JSON 对象里所有标量字段摊平成 Map（成绩明细那种键不固定的地方用） */
    fun flatten(o: JSONObject?): Map<String, String> {
        if (o == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (k in o.keys()) {
            val v = o.opt(k) ?: continue
            if (v == JSONObject.NULL) continue
            if (v is JSONObject || v is JSONArray) continue
            val s = str(o, k)
            if (s.isNotBlank()) out[k] = s
        }
        return out
    }

    /** 安全解析，坏 JSON 回 null（调用方应当回「对面回的东西认不出」，而不是当成空数据） */
    fun parse(text: String): JSONObject? {
        val t = text.trim()
        if (t.isEmpty()) return null
        return runCatching { JSONObject(t) }.getOrNull()
    }

    /**
     * 正方把成功/失败写在 `success` 或者 `status` 上，取值有 "1"/"true"。
     * 认不出时**回 false**（宁可多报一次「好像没成功」，不要谎报成功）。
     */
    fun success(o: JSONObject?): Boolean {
        val s = str(o, "success", "status", "result").lowercase()
        return s == "1" || s == "true" || s == "success" || s == "ok"
    }

    /** 正方把提示语写在好几个可能的地方，挨个找 */
    fun message(o: JSONObject?): String =
        str(o, "message", "msg", "errorMessage", "errMsg", "reason", "info", "error")
}
