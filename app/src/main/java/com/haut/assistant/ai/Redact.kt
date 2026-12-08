package com.haut.assistant.ai

/**
 * **统一脱敏**（2026-12-02，H3）。
 *
 * 三处都要用到同一张键表：网络日志、操作审计、轨迹导出。以前各写一套，
 * 加一个新密钥就要改三处，漏一处就等于把凭据发出去。这里做一处，别人只调用。
 *
 * 规则（保守，宁可多打码）：
 * - `key=value` 或 `"key":"value"`：键名命中表 → 值只留前后各 2 位（短值全打码）；
 * - `Bearer xxx` / `Cookie: xxx` 整段替换；
 * - **不改 URL 里的普通参数**（只打码名字命中的），避免把排查信息抹光。
 *
 * 纯逻辑，零 android 依赖。
 */
object Redact {

    /** 命中就打的键名（小写比较）。 */
    private val KEYS = listOf(
        "password", "pwd", "passwd", "token", "access_token", "refresh_token",
        "cookie", "sid", "session", "secret", "key", "authorization", "ticket", "sign"
    )

    /** 一句话最多处理多长（防止对超长回包做正则跑到卡）。 */
    const val MAX_INPUT = 200_000

    /** 打码一个值：长度 ≤4 全打；否则留首尾各 2 位。 */
    fun maskValue(v: String): String {
        if (v.length <= 4) return "***"
        return v.take(2) + "***" + v.takeLast(2)
    }

    fun text(raw: String): String {
        if (raw.isEmpty()) return raw
        var s = raw.take(MAX_INPUT)
        // JSON / query 两种形态：键名命中 → 值打码
        for (k in KEYS) {
            val reJson = Regex("(\"" + Regex.escape(k) + "\"\\s*:\\s*\")([^\"]*)(\")", RegexOption.IGNORE_CASE)
            s = reJson.replace(s) { m -> m.groupValues[1] + maskValue(m.groupValues[2]) + m.groupValues[3] }
            val reQuery = Regex("\\b(" + Regex.escape(k) + ")=([^&\\s;\"']+)", RegexOption.IGNORE_CASE)
            s = reQuery.replace(s) { m -> m.groupValues[1] + "=" + maskValue(m.groupValues[2]) }
        }
        // 头：`Cookie: xxx` / `Authorization: Bearer xxx`
        s = Regex("(?i)(cookie|authorization)\\s*:\\s*[^\\n\\r]+").replace(s) { m ->
            m.groupValues[1] + ": ***"
        }
        s = Regex("(?i)bearer\\s+[A-Za-z0-9._\\-]+").replace(s, "Bearer ***")
        return s
    }

    /** 给日志用的一句说明。 */
    fun notice(): String = "密码 / 票据 / Cookie 已打码；手机号等个人信息不主动收集。"
}
