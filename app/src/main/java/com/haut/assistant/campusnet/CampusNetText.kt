package com.haut.assistant.campusnet

/**
 * **校园网状态解析**（2026-11-30 实测打通）。
 *
 * ## 实测到的东西（本机 172.33.9.96，河南工业大学莲花街）
 * 认证服务器 `172.16.154.130:80`（**不是 801**），深澜 `SRunCGIAuthIntfSvr V1.18 B20180614`：
 *
 * | 路径 | 结果 |
 * |---|---|
 * | `/cgi-bin/rad_user_info?callback=cb` | **200，JSONP**，带在线 IP、上下行、累计流量与时长 |
 * | `/cgi-bin/get_challenge` | 200，能拿 token（登录用） |
 * | `/cgi-bin/rad_user_dm` | 200 但回 `sign_error`（**要额外签名，未打通**） |
 * | `/selfservice/`、`/eportal/` | 302 → `/index_1.html` → 又 302 到 `/srun_portal_pc` |
 *
 * 结论：**这台认证服务器没部署自助服务**，所以「别人的设备列表」拿不到；
 * 能拿到的是**本机这条会话**的状态与流量。界面上如实这么说。
 *
 * ## 流量口径
 * - `all_bytes` = **本次登录**以来上下行之和
 * - `sum_bytes`  = **这个账号累计**用了多少（跨会话，服务器记账）
 * - `sum_seconds` = 累计在线时长（秒）
 *
 * 两个都显示，因为学生最常问的两个问题不一样：
 * 「我这会儿下了多少」看前者，「我这学期用了多少」看后者。
 */
object CampusNetText {

    /** 认证服务器（实测：80 端口才是正主）。 */
    const val HOST = "172.16.154.130"
    const val PORT = 80

    /** 一次查询的结果。字段为 null = 接口没给（不补 0）。 */
    data class Info(
        val username: String = "",
        /** 本机在认证网里的 IP（`online_ip`）。 */
        val onlineIp: String = "",
        val mac: String = "",
        /** 本次登录起（Unix 秒）。 */
        val addTime: Long? = null,
        /** 心跳/下次保活（Unix 秒）。 */
        val keepalive: Long? = null,
        /** 本次下载字节。 */
        val bytesIn: Long? = null,
        /** 本次上传字节。 */
        val bytesOut: Long? = null,
        /** 本次上下行合计。 */
        val allBytes: Long? = null,
        /** 账号累计流量。 */
        val sumBytes: Long? = null,
        /** 账号累计在线秒数。 */
        val sumSeconds: Long? = null,
        /** 失败原因（成功空串）。 */
        val why: String = ""
    ) {
        /** 在线判据：有 online_ip 且不是 0.0.0.0。**不看 error 字段** —— 未登录时它也回 ok。 */
        val online: Boolean get() = onlineIp.isNotBlank() && onlineIp != "0.0.0.0"
        // 新回包不再保证带 user_name；只要读到在线地址或流量字段就说明数据有效。
        val ok: Boolean get() = why.isBlank() && (
            username.isNotBlank() || online || sumBytes != null || allBytes != null ||
                bytesIn != null || bytesOut != null
            )
    }

    /** 查询地址（JSONP，带一个随机 callback 名）。 */
    fun infoUrl(cb: String = "cb"): String =
        "http://" + HOST + ":" + PORT + "/cgi-bin/rad_user_info?callback=" + cb +
            "&_=" + System.currentTimeMillis()

    /**
     * 从回包里取 JSON 对象文本。
     *
     * 深澜两种形态都见过：`cb({...})` 的 JSONP，以及**纯 JSON**。
     * 也见过直接回 CSV 的老版本 —— 这里认 JSON/JSONP，CSV 交给 [parseCsv]。
     */
    fun stripJsonp(body: String): String {
        val t = body.trim()
        if (t.startsWith("{")) return t
        val i = t.indexOf('(')
        val j = t.lastIndexOf(')')
        return if (i >= 0 && j > i) t.substring(i + 1, j).trim() else t
    }

    /** 判据：回包里是不是 CSV（老版本 rad_user_info 直接回逗号串）。 */
    fun looksLikeCsv(body: String): Boolean {
        val t = body.trim()
        return t.isNotEmpty() && !t.startsWith("{") && t.count { it == ',' } >= 6 && !t.contains('(')
    }

    /**
     * 老版 CSV 的字段顺序（实测这条服务器 JSONP 与 CSV 都能回）：
     * `username, add_time, keepalive, bytes_in, bytes_out, ?, sum_bytes, sum_seconds, online_ip, …`
     */
    fun parseCsv(body: String): Info {
        val f = body.trim().split(",")
        if (f.size < 9) return Info(why = "CSV 字段不足（" + f.size + " 段）")
        fun num(i: Int): Long? = f.getOrNull(i)?.trim()?.toLongOrNull()
        return Info(
            username = f[0].trim(),
            addTime = num(1),
            keepalive = num(2),
            bytesIn = num(3),
            bytesOut = num(4),
            sumBytes = num(6),
            sumSeconds = num(7),
            onlineIp = f[8].trim(),
            allBytes = (num(3) ?: 0L) + (num(4) ?: 0L)
        )
    }

    /** 字节说成人话：`3.7 GB`。 */
    fun bytesText(v: Long?): String {
        if (v == null) return "—"
        if (v < 0) return "—"
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var x = v.toDouble()
        var i = 0
        while (x >= 1024.0 && i < units.size - 1) { x /= 1024.0; i++ }
        return if (i == 0) v.toString() + " B"
        else String.format(java.util.Locale.US, "%.1f %s", x, units[i])
    }

    /** 秒说成人话：`10 天 1 小时`。 */
    fun durationText(seconds: Long?): String {
        if (seconds == null || seconds < 0) return "—"
        val d = seconds / 86400
        val h = (seconds % 86400) / 3600
        val m = (seconds % 3600) / 60
        return when {
            d > 0 -> d.toString() + " 天 " + h + " 小时"
            h > 0 -> h.toString() + " 小时 " + m + " 分"
            else -> m.toString() + " 分钟"
        }
    }

    /** 一行摘要：`在线 · 172.33.9.96 · 本次 4.9 GB（下 3.7 / 上 1.2）`。 */
    fun summaryLine(info: Info): String {
        if (!info.ok) return info.why.ifBlank { "这次没查到校园网状态" }
        if (!info.online) return "未在线（认证服务器说这台机器现在没有在线会话）"
        return "在线 · " + info.onlineIp + " · 本次 " + bytesText(info.allBytes) +
            "（下 " + bytesText(info.bytesIn) + " / 上 " + bytesText(info.bytesOut) + "）"
    }

    /** 累计那一行：`累计 347.8 GB · 累计在线 10 天 1 小时`。 */
    fun totalLine(info: Info): String =
        "累计 " + bytesText(info.sumBytes) + " · 累计在线 " + durationText(info.sumSeconds)

    /**
     * 设备列表为什么没有 —— 一句实话，不是「功能开发中」。
     *
     * 依据：本机实测 `/selfservice/` 与 `/eportal/` 都 302 到登录页，
     * `/cgi-bin/rad_user_dm` 回 `sign_error`（要额外签名，未打通）。
     */
    const val DEVICE_LIST_WHY =
        "这台认证服务器没开自助服务（/selfservice 和 /eportal 都跳回登录页），" +
            "设备列表那个接口（rad_user_dm）要额外签名、还没打通。" +
            "所以这里只报本机这条会话，不猜别的设备。"
}
