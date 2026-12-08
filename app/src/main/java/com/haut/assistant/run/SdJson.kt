package com.haut.assistant.run

import org.json.JSONArray
import org.json.JSONObject

/**
 * 把 Kotlin 的 `Map` / `List` 递归转成 `org.json` 的类型。
 *
 * ## 为什么需要它（2026-10-27 真机事故）
 *
 * 自由跑完赛把 `pois` / `stepList` / `paceList` 以 `List<Map<String, Any?>>` 直接塞进 `JSONObject.put`。
 * **Android 的 `JSONObject.put(String, Object)` 不包装集合**（它只是往内部 Map 里存对象），
 * 真正序列化时这些 `LinkedHashMap` 被当成普通对象写成了
 * `[{index=1, lat=34.74…}]` —— 这是 `Map.toString()` 的形态，不是 JSON。
 * 服务端收到这种体，一律回 **1002「参数不合法」**，轨迹一条都落不了库。
 *
 * 证据：`_work/haut_freerun_probe.js` 对同一条未完成记录连发两种体 ——
 * 数组里放字符串 → `1002`；数组是真 JSON → `code 0`。
 *
 * ## 怎么用
 *
 * `SdApi.post()` 在拼请求体时统一过一遍 [jsonSafe]，所以**调用点继续传 Kotlin 集合就行**，
 * 不用每个接口各写一份 `JSONArray(...)`。
 */
fun jsonSafe(value: Any?): Any? = when (value) {
    null -> JSONObject.NULL
    is Map<*, *> -> JSONObject().also { out ->
        for ((k, v) in value) {
            out.put(k?.toString() ?: "", jsonSafe(v))
        }
    }
    is Iterable<*> -> JSONArray().also { arr ->
        for (v in value) arr.put(jsonSafe(v))
    }
    is Array<*> -> JSONArray().also { arr ->
        for (v in value) arr.put(jsonSafe(v))
    }
    is IntArray -> JSONArray().also { arr -> for (v in value) arr.put(v) }
    is DoubleArray -> JSONArray().also { arr -> for (v in value) arr.put(v) }
    else -> value
}
