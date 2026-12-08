package com.haut.assistant.campusnet

import java.net.HttpURLConnection
import java.net.URL

/**
 * 校园网「断没断」的判断与退避节奏（2026-12-08 用户要求：增加校园网断线重连）。
 *
 * ## 能做什么、不能做什么（先说清楚）
 *
 * - **能**：判断当前到底通不通（不是看 Wi-Fi 亮没亮 —— 连着 SSID 但没认证时
 *   Wi-Fi 照样是「已连接」），掉线时记一条消息并弹一条通知，点通知直接进学校的
 *   认证页。
 * - **不能**：替你把认证请求发出去。门户认证的账号格式与一次性参数（`wlanuserip`、
 *   `acid`、`nasip` 这类）每台机器、每次掉线都不一样，没有真机抓包无法写死；
 *   硬编一套只会在某些网段上「看起来成功了、其实没认证」。
 *
 * 所以这里的「重连」= **自动发现掉线 + 一键回到认证页**，而不是伪造一个登录请求。
 * 这句话必须与界面文案一致，不许写成「自动重连成功」。
 */
object Reconnect {

    /** 探针地址：国内可达、只回 204 的经典地址（小米的 generate_204）。 */
    const val PROBE_URL = "http://connect.rom.miui.com/generate_204"

    /** 学校认证页（校园网自助服务/认证入口）。 */
    const val PORTAL_URL = "http://172.16.154.130"

    /** 探针超时。太长会把「网慢」误判成「断了」。 */
    const val TIMEOUT_MS = 4_000

    /** 连续失败几次才算真断（偶发丢一个包不算）。 */
    const val FAILS_TO_DOWN = 2

    /** 连续成功几次才算恢复（同理，别一恢复就急着报好后立刻又断）。 */
    const val OKS_TO_UP = 2

    /** 退避上限：最多 5 分钟探一次，别再密了。 */
    const val MAX_GAP_MS = 300_000L

    /** 第 [n] 次失败之后隔多久再探（单位毫秒）。n 从 1 开始。 */
    fun gapMs(n: Int): Long {
        val base = 15_000L
        val shift = (n - 1).coerceIn(0, 5)
        return (base shl shift).coerceAtMost(MAX_GAP_MS)
    }

    /**
     * 掉线时的通知正文。**不说「已自动重连」** —— 我们只做到「带你去认证页」。
     */
    fun downText(fails: Int): String =
        "连着 Wi-Fi 但出不去网，可能要在认证页重新登录一次。点了就去学校认证页。"

    /** 恢复时的通知正文。 */
    fun upText(downSeconds: Long): String {
        if (downSeconds <= 0) return "网又通了。"
        val m = downSeconds / 60
        val s = downSeconds % 60
        val took = if (m > 0) "${m} 分 ${s} 秒" else "${s} 秒"
        return "网又通了（断了 $took）。"
    }

    /**
     * 真的发一次探针。**必须在 IO 线程调用**。
     *
     * 判据只看状态码：204 或 200 都算通（有的网关会把 204 改写成 200 的空页面）；
     * 拿到别的（302 到认证页、HTML 登录页）一律算「没通」—— 那正是需要重登的现场。
     */
    fun probe(): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(PROBE_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", "haut-assistant/1.0")
            }
            val code = conn.responseCode
            code == 204 || code == 200
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}
