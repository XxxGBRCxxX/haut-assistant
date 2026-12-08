package com.haut.assistant.venue

/**
 * 「抢场地」的判据层（2026-12-08）。
 *
 * 这一层只管**算**，不碰网络：把「时段 + 容量 + 已约人数」算成余量、排好优先级、
 * 生成一行行给界面看的文字、以及提交之后把服务器的话翻译成人话。
 *
 * 三条硬规矩：
 * 1. **容量读不出来时不许当 0**（那是「约满」），要单独标成「不知道」。
 * 2. **余量负数按 0 显示**（超卖是服务器那边的事，界面上不出现 −2）。
 * 3. **判词只认确定的字**：`success=true` 才算成功，其余一律按失败原文照说。
 */
object VenueBook {

    /** 一行待约的时段。 */
    data class Row(
        val intervalId: Long,
        val start: String,
        val end: String,
        val alias: String,
        val capacity: Int,
        val booked: Int
    ) {
        /** 余量；容量未知时回 -1（界面写「不知道」而不是 0）。 */
        val remaining: Int get() = if (capacity <= 0) -1 else (capacity - booked).coerceAtLeast(0)

        val full: Boolean get() = remaining == 0
        val unknown: Boolean get() = remaining < 0
    }

    /** 把「时段表 + 已约人数」拼成行；顺序保持服务器给的顺序（它自己按时间排好了）。 */
    fun rows(slots: List<VenueApi.Slot>, booked: Map<Long, Int>): List<Row> =
        slots.map { s ->
            Row(
                intervalId = s.intervalId,
                start = s.start,
                end = s.end,
                alias = s.alias,
                capacity = s.capacity,
                booked = booked[s.intervalId] ?: 0
            )
        }

    /** 一行文字：`18:00-19:20 乒乓球 · 剩 3/24`。 */
    fun line(r: Row): String {
        val head = r.start + "-" + r.end
        val name = if (r.alias.isBlank()) "" else " " + r.alias
        val tail = when {
            r.unknown -> " · 余量不知道"
            r.full -> " · 已约满"
            else -> " · 剩 " + r.remaining + "/" + r.capacity
        }
        return head + name + tail
    }

    /** 还能约的行（余量 > 0）。 */
    fun open(rows: List<Row>): List<Row> = rows.filter { it.remaining > 0 }

    /** 挑第一个还能约的（按服务器顺序 = 时间顺序）；都满了回 null。 */
    fun firstOpen(rows: List<Row>): Row? = open(rows).firstOrNull()

    /**
     * 整页的一句话总结。`day` 是看的是哪一天（"今天"/"明天"/"后天"/具体日期）——
     * 看明天的时候说「今天没放时段」是骗人的。
     */
    fun summary(rows: List<Row>, day: String = "今天"): String = when {
        rows.isEmpty() -> day + "这个场地没有放时段（可能是闭馆日，也可能要提前一天约）"
        open(rows).isEmpty() && rows.any { it.unknown } -> "有余量读不出来，先刷新一次；读不出来就不替你约"
        open(rows).isEmpty() -> "全部约满了"
        else -> "还能约 " + open(rows).size + " 个时段"
    }

    /** 提交回包 → 一句话。`ok` 只由服务器说了算。 */
    fun verdict(ok: Boolean, msg: String): String {
        val m = msg.trim()
        return when {
            ok && m.isBlank() -> "约上了"
            ok -> m
            m.isBlank() -> "没约上，服务器没说原因"
            else -> "没约上：" + m
        }
    }

    /** 抢失败时给一句能动手的建议（不重复服务器的原话）。 */
    fun advice(msg: String): String {
        val m = msg
        return when {
            m.contains("登录") || m.contains("失效") -> "去账号页重新登录一次学习通，再回来试"
            m.contains("上限") || m.contains("限制") -> "这个账号今天已经约过了，明天再来"
            m.contains("黑名单") -> "账号被限制了，得去场馆那边处理"
            m.contains("满") || m.contains("已约") -> "换一个时段，或者等有人取消"
            else -> "过一会儿再试；一直不行就去网页上约"
        }
    }
}
