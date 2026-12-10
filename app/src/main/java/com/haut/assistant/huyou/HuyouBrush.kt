package com.haut.assistant.huyou

import java.security.MessageDigest

/**
 * 「狐友刷浏览」的判据层（2026-12-10）。
 *
 * 参考 `tools/01-qqbot/.../astrbot_plugin_haut_campus/huyou_proto.py` 的实测结论：
 *
 *  - 浏览数**不是实时指标**：跑完当场只涨一部分，20~25 秒后才落账（`SETTLE_MS`）；
 *  - 一条上报 = +1 浏览；**一次请求里把同一个 feedId 重复放进 `feedIdList` 数组**，
 *    一次就记 batch 次（20 条 → +20，100 条 → +100）；字符串逗号串不认；
 *  - 匿名即可，不需要登录，也不需要 Cookie。
 *
 * 这个文件只放纯逻辑（能单测）：解析帖子号、签名、请求体、估时、进度话术。
 * 真正发请求在 [HuyouClient]，界面在 `ui/HuyouScreen.kt`。
 */
object HuyouBrush {

    const val BASE = "https://cs-ol.sns.sohu.com"
    const val SHOW_PATH = "/v7/feeds/show"
    const val REPORT_URL = "https://opapi-ol.sns.sohu.com/openapi/pingback/log/h5Report"

    const val APPID = "330009"
    const val APP_VERSION = "6.24.0"
    const val SALT = "iRdd30902004306B"
    const val SUB_CHANNEL = "share_M10000063"
    const val UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X) " +
        "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.0 Mobile/15E148 Safari/604.1"

    /** 每次打开的净增量（qqbot 那边实测的平均值，只用于估算）。 */
    const val VIEWS_PER_OPEN = 1.9

    /** 发完到浏览数落账的等待（20~25 秒）；界面照这个提醒，不假装实时。 */
    const val SETTLE_MS = 25_000L

    /** 一次任务最多发多少条上报，防止手滑写个 100000 把号刷坏。 */
    const val MAX_TARGET = 5_000

    /**
     * 速度档：间隔 / 一次塞几条 / 并发几路。
     *
     * `批量` 是唯一「一次请求记多条」的档 —— 单条档再快也只是 1:1，
     * 想快就得靠 batch，而不是把间隔压到 0（压到 0 只会被限流丢掉）。
     */
    data class Speed(
        val key: String,
        val label: String,
        val intervalMs: Long,
        val batch: Int,
        val workers: Int,
        val note: String
    )

    val SPEEDS: List<Speed> = listOf(
        Speed("标准", "标准", 1_000L, 1, 1, "一次一条，最稳"),
        Speed("高速", "高速", 860L, 1, 1, "略快一点"),
        Speed("极速", "极速", 720L, 1, 2, "两路并发，仍是一条一条记"),
        Speed("批量", "批量", 300L, 20, 5, "一次请求记 20 条，实测最快也最容易被清洗")
    )

    fun speedOf(key: String): Speed =
        SPEEDS.firstOrNull { it.key == key || it.label == key } ?: SPEEDS.first()

    /**
     * 从整段文字里挑帖子号。
     *
     * 支持：纯数字、`?feedId=123`、`/feed/123`、分享文案里夹的 15~25 位数字。
     * 认不出回空串 —— 界面要说「没认出帖子号」，不拿别的数字顶替。
     */
    fun parseFeedId(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return ""
        if (s.all { it.isDigit() } && s.length >= 10) return s
        rx("""[?&]feedId=(\d+)""")?.find(s)?.let { return it.groupValues[1] }
        rx("""/feed/(\d+)""")?.find(s)?.let { return it.groupValues[1] }
        rx("""(\d{15,25})""")?.find(s)?.let { return it.groupValues[1] }
        return ""
    }

    private fun rx(pattern: String): Regex? = runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrNull()

    /** `sig = md5(按 key 升序拼 k=v + SALT)`，与 qqbot 那份逐字一致。 */
    fun sign(params: Map<String, String>): String {
        val joined = params.keys.sorted().joinToString("") { "$it=${params[it]}" }
        return md5(joined + SALT)
    }

    /** `/v7/feeds/show` 的完整 query（含 sig），用于读曝光数。 */
    fun showQuery(feedId: String, flyer: String): String {
        val p = linkedMapOf(
            "feed_id" to feedId,
            "flyer" to flyer,
            "appid" to APPID,
            "app_key_vs" to APP_VERSION
        )
        p["sig"] = sign(p)
        return p.entries.joinToString("&") { "${it.key}=${it.value}" }
    }

    /**
     * 上报体（一次请求记 [batch] 条）。
     *
     * **batch > 1 必须是 JSON 数组**，且里面重复同一个 feedId；写成 `"id,id"` 这种逗号串整串不认。
     */
    fun body(feedId: String, batch: Int, sessionId: String, nowMs: Long): String {
        val n = batch.coerceAtLeast(1)
        val list = if (n > 1) {
            (1..n).joinToString(",", prefix = "[", postfix = "]") { "\"$feedId\"" }
        } else {
            "\"$feedId\""
        }
        return buildString {
            append("{\"publicMeta\":{")
            append("\"deviceId\":\"\",\"sessionId\":\"").append(sessionId).append("\",")
            append("\"userId\":\"\",\"passportId\":\"\",\"tel\":\"\",\"channelId\":\"\",")
            append("\"subChannelId\":\"").append(SUB_CHANNEL).append("\",")
            append("\"createTime\":").append(nowMs).append(",\"submitTime\":").append(nowMs).append(',')
            append("\"version\":\"\",\"os\":\"O_IOS\",\"event\":\"E_PAGE_VIEW\"},")
            append("\"pageViewMeta\":{\"pageEnum\":\"P_FEED_DETAIL_H5\",\"feedIdList\":")
            append(list).append("}}")
        }
    }

    /** 要发多少次请求（按 batch 折算；need<=0 回 0）。 */
    fun requests(need: Int, batch: Int): Int {
        if (need <= 0) return 0
        val b = batch.coerceAtLeast(1)
        return (need + b - 1) / b
    }

    /** 预估要跑多久（秒）。批量档按 workers 摊。 */
    fun etaSeconds(need: Int, speed: Speed): Int {
        val req = requests(need, speed.batch)
        if (req == 0) return 0
        val w = speed.workers.coerceAtLeast(1)
        return ((req + w - 1) / w * speed.intervalMs / 1000L).toInt()
    }

    fun humanDuration(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        if (s < 60) return "$s 秒"
        val m = s / 60
        val r = s % 60
        if (m < 60) return "$m 分 ${r.toString().padStart(2, '0')} 秒"
        return "${m / 60} 小时 ${(m % 60).toString().padStart(2, '0')} 分"
    }

    /** 进度一行：已发多少条、目标多少、预计还差多久。 */
    fun progressText(sent: Int, need: Int, speed: Speed): String {
        val done = sent.coerceAtLeast(0)
        val left = (need - done).coerceAtLeast(0)
        if (need <= 0) return "还没设目标"
        val pct = (done * 100 / need).coerceIn(0, 100)
        return if (left == 0) {
            "已发 $done 条（目标 $need），等落账"
        } else {
            "已发 $done / $need 条（$pct%），还要 ${humanDuration(etaSeconds(left, speed))}"
        }
    }

    /** 落账判词：不把「还没跳」说成「失败」。 */
    fun settleText(before: Int, after: Int, sent: Int): String {
        if (before < 0) return "开始前没读到浏览数，这次只能看已发 $sent 条"
        if (after < 0) return "发完没读到浏览数；已发 $sent 条，过一会儿再点「查一次」"
        val delta = after - before
        return if (delta > 0) {
            "浏览数 $before → $after（+$delta），本次发了 $sent 条"
        } else {
            "浏览数还是 $before；已发 $sent 条，落账有延迟，过 25 秒再点「查一次」"
        }
    }

    /** 从 show 回包里抠曝光数；抠不到回 -1（**不拿 0 冒充**）。 */
    fun exposureOf(json: String): Int {
        rx(""""exposureCount"\s*:\s*(-?\d+)""")?.find(json)?.let {
            return it.groupValues[1].toIntOrNull() ?: -1
        }
        return -1
    }

    /** 从 show 回包里抠正文首行，做「这次刷的是哪条」的确认。 */
    fun titleOf(json: String): String {
        val m = rx(""""content"\s*:\s*"((?:[^"\\]|\\.)*)"""")?.find(json) ?: return ""
        val raw = m.groupValues[1]
            .replace("\\n", " ")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .trim()
        if (raw.isEmpty()) return ""
        return if (raw.length > 40) raw.take(40) + "…" else raw
    }

    private fun md5(text: String): String {
        val d = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(d.size * 2)
        for (b in d) sb.append(((b.toInt() shr 4) and 0xF).toString(16)).append((b.toInt() and 0xF).toString(16))
        return sb.toString()
    }
}
