package com.haut.assistant.run

import org.json.JSONObject

/**
 * **闪动会话字段的兜底规则**（2026-12-13）。
 *
 * 背景：登录成功后 `token` 一定有，`satoken` 却**不一定在回包正文里**。
 * 缺了它，服务端对所有业务接口（排行榜、跑步记录、提交）一律回
 * `1516 请登录后操作！` —— 用户看到的就是「登录成功，但排行榜打不开」。
 *
 * 实测两种来源：
 * 1. 正文：`data.satoken`（老账号），个别版本是 `data.saToken` / 顶层 `satoken`；
 * 2. **响应头**：`satoken` / `sa-token`（同一枚，登录那次就带回来了）。
 *
 * 这里只做「按顺序取第一个非空」，**取不到就回空串**，绝不拿 token 冒充。
 */
object SdSessionFields {

    /** 正文里认这些键（大小写都试）。 */
    private val KEYS = listOf("satoken", "saToken", "sa_token", "satokenValue")

    /**
     * @param json 登录回包（整包，不是 `data`）
     * @param headerSatoken 响应头里取到的值；没有就传空串
     */
    fun satokenOf(json: JSONObject, headerSatoken: String = ""): String {
        val boxes = listOfNotNull(json.optJSONObject("data"), json)
        for (box in boxes) {
            for (k in KEYS) {
                val v = box.optString(k).trim()
                if (v.isNotBlank()) return v
            }
        }
        return headerSatoken.trim()
    }

    /** 回包里有没有 satoken（给「要不要再补一次请求」用）。 */
    fun hasInBody(json: JSONObject): Boolean {
        val boxes = listOfNotNull(json.optJSONObject("data"), json)
        for (box in boxes) for (k in KEYS) if (box.optString(k).isNotBlank()) return true
        return false
    }
}
