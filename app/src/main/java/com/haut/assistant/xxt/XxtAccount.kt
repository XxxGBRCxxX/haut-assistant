package com.haut.assistant.xxt

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * 学习通多账号的账号模型（**纯逻辑**，可单测）——2026-11-19 用户要求：
 *
 * > 学习通不做成切号，而是添加账号、批量登录、批量退登、删除账号；
 * > 每个账号都用随机设备ID
 *
 * ## 为什么「不做切号」是对的
 * 切号 = 同一时刻只有一个登录态。而真实场景是「我这门课用自己的号签、那门课用室友的号签」——
 * 需要**同时持有多个登录态**。所以是「账号列表 + 每账号一份独立 Cookie」。
 *
 * ## deviceId 为什么要每账号随机
 * 学习通按 **uid + 设备** 记「这台机器是谁」。多个账号共用一个 deviceId，
 * 服务端一眼就能看出「同一台手机登了五个号」。
 * 每个账号一份**固定但互不相同**的 deviceId，看起来就是五台不同的手机。
 *
 * **注意「固定」**：同一账号每次登录必须用**同一个** deviceId —— 每次换一个反而更可疑
 * （同一个人天天换手机）。所以它由 `md5(uname)` 派生，**确定性**、不随机。
 */
object XxtAccount {

    /** 一个账号。 */
    data class Entry(
        /** 手机号（登录名，也是唯一键）。 */
        val uname: String,
        /** 服务端 uid（登录后拿到）。 */
        val uid: String = "",
        /** 学校 id。 */
        val fid: String = "0",
        /** 姓名（用于界面上区分是谁）。 */
        val name: String = "",
        /** 这个账号专用的设备号（32 位小写 hex，确定性派生）。 */
        val deviceId: String = "",
        /** 最后一次成功登录的时刻（0 = 没登录过）。 */
        val loginAt: Long = 0L
    ) {
        /** 有没有可用会话（登录过、且 uid 不空）。 */
        val loggedIn: Boolean get() = uid.isNotBlank() && loginAt > 0L

        /**
         * 界面上那一行：`张三（138****0000）`。
         *
         * ## 为什么 name 要过一道 [looksLikeHash]
         * 学习通登录接口回的 `name` 有时是一串 32 位以上的十六进制（2026-11-19 截图里
         * 整屏都是 `da0883eb5260151e…`）—— 那不是姓名，是某个内部标识。
         * 直接显示它，用户在账号列表里根本分不清哪个是哪个。
         */
        val label: String get() = buildString {
            append(if (name.isNotBlank() && !looksLikeHash(name)) name else "未命名")
            append("（")
            append(maskPhone(uname))
            append("）")
        }
    }

    /** 手机号打码：`138****0000`。认不出长度就原样。 */
    fun maskPhone(phone: String): String {
        val p = phone.trim()
        if (p.length < 7) return p
        return p.substring(0, 3) + "****" + p.substring(p.length - 4)
    }

    /**
     * 由登录名派生一个**确定性**的设备号（32 位小写 hex）。
     *
     * 为什么不是真随机：同一账号每次登录必须是同一台设备。
     * 为什么不是全局固定：多个账号共用一个设备号会被看出「一台手机登了五个号」。
     *
     * @param uname 登录名（手机号）
     */
    fun deviceIdOf(uname: String): String {
        val seed = "haut-xxt-device|" + uname.trim() + "|v1"
        return runCatching {
            val md = MessageDigest.getInstance("MD5")
            val d = md.digest(seed.toByteArray(Charsets.UTF_8))
            d.joinToString("") { b -> String.format("%02x", b) }
        }.getOrDefault("")
    }

    /** 列表 → JSON 文本。 */
    fun encodeList(list: List<Entry>): String {
        val arr = JSONArray()
        for (e in list) {
            arr.put(JSONObject().apply {
                put("u", e.uname)
                put("id", e.uid)
                put("f", e.fid)
                put("n", e.name)
                put("d", e.deviceId)
                put("t", e.loginAt)
            })
        }
        return arr.toString()
    }

    /** JSON 文本 → 列表；坏条目跳过（不因一条脏数据丢掉整个账号列表）。 */
    fun parseList(text: String): List<Entry> {
        if (text.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Entry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val uname = o.optString("u").trim()
            if (uname.isBlank()) continue
            out.add(
                Entry(
                    uname = uname,
                    uid = o.optString("id"),
                    fid = o.optString("f").ifBlank { "0" },
                    name = o.optString("n"),
                    // 老数据里没有设备号时**现算一个**（确定性，与登录时用的一致）
                    deviceId = o.optString("d").ifBlank { deviceIdOf(uname) },
                    loginAt = o.optLong("t", 0L)
                )
            )
        }
        return out
    }

    /** 添加或更新一个账号（按 uname 去重）；返回新列表。 */
    fun upsert(list: List<Entry>, e: Entry): List<Entry> {
        val copy = list.filterNot { it.uname == e.uname }.toMutableList()
        copy.add(e)
        return copy.sortedBy { it.uname }
    }

    /** 删除一个账号；返回新列表。 */
    fun remove(list: List<Entry>, uname: String): List<Entry> =
        list.filterNot { it.uname == uname }

    /** 批量结果里的一句：`张三 成功` / `李四 没有这门课`。 */
    fun resultLine(name: String, ok: Boolean, reason: String = ""): String =
        if (ok) name + " 成功" else name + " " + (reason.ifBlank { "失败" })
}

    /**
     * 这个字符串看起来像不像一串哈希（不是人名）。
     *
     * 判据：**长度 ≥ 24 且全是十六进制字符**。真实姓名不可能长这样
     * （中文名 2–4 字、拼音名最多二十来个字母且不会有 `0-9a-f` 混排的规律）。
     */
    fun looksLikeHash(s: String): Boolean {
        val v = s.trim()
        if (v.length < 24) return false
        return v.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }