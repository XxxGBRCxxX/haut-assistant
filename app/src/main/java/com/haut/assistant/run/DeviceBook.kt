package com.haut.assistant.run

import java.security.MessageDigest

/**
 * 账号 ↔ 设备 id 的账本（**纯逻辑**，可单测）。
 *
 * ## 为什么要「一个账号一台设备」（2026-10-29 用户要求）
 * 闪动按「账号 + 设备」记账，有两条硬规则：
 * - `1532`：**一个账号一天能登录的手机台数有限**（实测 `15039885824` 今天换第 3 台就被拒）；
 * - `2999`：账号级风控（与设备无关，换 id 也救不了）。
 *
 * 所以「所有账号共用一台设备」的做法两头受罪：同一天在多个账号之间倒腾同一台设备，
 * 既容易撞 `1532`，也让「同一台设备反复起跑/作废」更像脚本。
 * 这里给**每个账号配一台固定的设备 id**：同一账号永远用同一台，不同账号各不相同。
 *
 * ## 生成规则
 * 首次遇到某个账号时，用 `md5(账号 + 盐)` 取 32 位十六进制当设备 id ——
 * **同一个账号每次都算出同一个值**（可复现、可对账），不需要额外存储也能保持一致；
 * 用户若手动改过，就以账本里存的为准（[deviceFor] 的 `stored` 优先）。
 */
object DeviceBook {

    /** 生成用的盐；换它会让所有「自动生成」的 id 变一批（**别随便动**）。 */
    const val SALT = "haut-assistant-device-v1"

    /** 设备 id 的长度（闪动收的就是 32 位十六进制）。 */
    const val LEN = 32

    /** 账本里的分隔符；用 `;` 和 `=`，都不出现在手机号与十六进制里。 */
    private const val PAIR_SEP = ";"
    private const val KV_SEP = "="

    /** 账号归一化：去掉空格与横线（`150 3988 5824` → `15039885824`）。 */
    fun keyOf(account: String): String =
        account.filter { !it.isWhitespace() && it != '-' }.trim()

    /**
     * 由账号**确定性地**生成一个 32 位十六进制设备 id。
     * 空账号回空串（调用方据此退回本机默认 id）。
     */
    fun generate(account: String): String {
        val k = keyOf(account)
        if (k.isEmpty()) return ""
        val d = MessageDigest.getInstance("MD5").digest((k + "|" + SALT).toByteArray())
        val sb = StringBuilder(LEN)
        for (b in d) sb.append(String.format("%02x", b))
        return sb.toString()
    }

    /** 这一行账本用的是不是合法形态（32 位小写十六进制）。 */
    fun looksValid(id: String): Boolean =
        id.length == LEN && id.all { it in '0'..'9' || it in 'a'..'f' }

    /** 账本编码：`账号=设备id;账号=设备id`（按账号排序，输出稳定）。 */
    fun encode(map: Map<String, String>): String =
        map.entries
            .filter { keyOf(it.key).isNotEmpty() && it.value.isNotBlank() }
            .sortedBy { keyOf(it.key) }
            .joinToString(PAIR_SEP) { keyOf(it.key) + KV_SEP + it.value.trim() }

    /** 账本解析：认不出的片段一律丢，不猜。 */
    fun parse(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        if (text.isBlank()) return out
        for (part in text.split(PAIR_SEP)) {
            val i = part.indexOf(KV_SEP)
            if (i <= 0) continue
            val k = keyOf(part.substring(0, i))
            val v = part.substring(i + 1).trim()
            if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
        }
        return out
    }

    /**
     * 这个账号该用哪台设备：
     * 1. 账本里存过 → 用存的（用户手动改过的以它为准）；
     * 2. 没存过 → 用 [generate] 算出的固定值（同一账号永远同一个）。
     *
     * @return 空串表示账号也是空的（调用方退回本机默认 id）
     */
    fun deviceFor(account: String, stored: Map<String, String>): String {
        val k = keyOf(account)
        if (k.isEmpty()) return ""
        val hit = stored[k]
        if (hit != null && hit.isNotBlank()) return hit.trim()
        return generate(k)
    }

    /** 把某个账号的 id 写进账本（返回新的账本文本）。 */
    fun put(book: String, account: String, deviceId: String): String {
        val map = parse(book).toMutableMap()
        val k = keyOf(account)
        if (k.isEmpty()) return encode(map)
        if (deviceId.isBlank()) map.remove(k) else map[k] = deviceId.trim()
        return encode(map)
    }

    /** 账本里这个账号现在记的是不是**用户手填**的值（用来在界面上标「自定义」）。 */
    fun isCustom(book: String, account: String): Boolean {
        val k = keyOf(account)
        return k.isNotEmpty() && parse(book)[k]?.isNotBlank() == true
    }
}
