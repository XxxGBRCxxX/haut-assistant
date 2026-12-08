package com.haut.assistant.ai

/**
 * **每轮实际发出去多少字**（2026-12-04 用户要求「设置里能看到每轮实际发了多少字」）。
 *
 * ## 为什么要拆成四份
 * 「这个月怎么这么慢/这么贵」这种问题，只看一个总数是答不了的：
 * - [Parts.seed] 能力表（工具清单 + 协议）：**每轮都注入**时它占大头；
 * - [Parts.carry] 工具返回：一轮里可能来回好几次，越滚越长；
 * - [Parts.context] 本机上文块（会话在服务端没有 id 时补的那段）；
 * - [Parts.question] 用户这句话本身。
 *
 * 四份一拆，设置页那行就能直接告诉用户「提示词占 78%，切成只第一次注入能省这么多」，
 * 而不是让人自己盯着两个长度数字猜。
 *
 * ## 存法
 * 只有一个偏好键，值是一行文本：`seed,carry,context,question,atMs`。
 * 解析认不出来就回 null（**不猜、不补 0 冒充真数据**）——界面据此说「还没有数据」。
 */
object PromptSize {

    /** 一轮请求的四个来源（字）。 */
    data class Parts(
        val seed: Int = 0,
        val carry: Int = 0,
        val context: Int = 0,
        val question: Int = 0
    ) {
        val total: Int get() = seed + carry + context + question

        /** 什么都没发（用来判「还没有数据」）。 */
        val empty: Boolean get() = total <= 0
    }

    /** 一条记录 = 四份 + 发生时刻。 */
    data class Record(val parts: Parts, val atMs: Long)

    /** 从四段原文直接量（调用方传字符串，这里只管长度）。 */
    fun of(seed: String, carry: String, context: String, question: String): Parts = Parts(
        seed = seed.length,
        carry = carry.length,
        context = context.length,
        question = question.length
    )

    fun encode(parts: Parts, atMs: Long): String =
        listOf(parts.seed, parts.carry, parts.context, parts.question, atMs).joinToString(",")

    /** 解析存储值；格式不对、数字为负、全 0 一律回 null。 */
    fun decode(raw: String): Record? {
        val seg = raw.trim().split(",")
        if (seg.size != 5) return null
        // 前四段是字数（Int 装得下），第五段是**毫秒时刻**——它比 Int 大得多，
        // 一起按 Int 解析会让每条记录都变成「认不出来」（2026-12-04 踩过：
        // 单测里 encode 完立刻 decode 回 null，界面永远显示「还没有发过」）。
        val n = seg.take(4).map { it.trim().toIntOrNull() ?: return null }
        if (n.any { it < 0 }) return null
        val atMs = seg[4].trim().toLongOrNull() ?: return null
        if (atMs < 0L) return null
        val parts = Parts(n[0], n[1], n[2], n[3])
        if (parts.empty) return null
        return Record(parts, atMs)
    }

    /**
     * 一行摘要：`上一轮共 1,842 字（提示词 640 · 工具返回 0 · 上文 320 · 问题 22）`。
     * 为 0 的那几项不写，免得一行里全是「0」。
     */
    fun line(parts: Parts): String {
        if (parts.empty) return "还没有发过：发一条消息后再来看这里。"
        val bits = ArrayList<String>()
        if (parts.seed > 0) bits.add("提示词 " + num(parts.seed))
        if (parts.carry > 0) bits.add("工具返回 " + num(parts.carry))
        if (parts.context > 0) bits.add("上文 " + num(parts.context))
        if (parts.question > 0) bits.add("问题 " + num(parts.question))
        return "上一轮共 " + num(parts.total) + " 字（" + bits.joinToString(" · ") + "）"
    }

    /**
     * 一句建议：提示词占比过半就说明「每轮都注入」在这个场景下太贵了。
     * 只在真能给出建议时说，凑不出来的比例不硬编一句。
     */
    fun hint(parts: Parts): String {
        if (parts.empty) return ""
        // **总量太小时不给建议**：一百多个字里提示词占八成，也省不出什么，
        // 那句「切成只注入一次」只会变成噪音（2026-12-04 单测里就是这么暴露的）。
        if (parts.total < HINT_MIN_TOTAL) return ""
        val pct = parts.seed * 100 / parts.total
        return when {
            pct >= 60 -> "提示词占 " + pct + "%：嫌慢的话可以把注入模式切成「只注入一次」。"
            parts.carry * 100 / parts.total >= 50 -> "这次大半是工具返回：说明模型连着调了好几轮工具。"
            else -> ""
        }
    }

    /** 低于这个总量就不出建议（见 [hint]）。 */
    const val HINT_MIN_TOTAL = 1_500

    /** 百分比取整（0..100），除数为 0 时回 0。 */
    fun pct(part: Int, total: Int): Int =
        if (total <= 0 || part <= 0) 0 else (part.toLong() * 100 / total).toInt().coerceIn(0, 100)

    /** 千位分组（`1234` → `1,234`）：中文界面里读长数字更省事。 */
    fun num(n: Int): String {
        val neg = n < 0
        var s = Math.abs(n.toLong()).toString()
        val sb = StringBuilder()
        var i = s.length
        while (i > 0) {
            val from = (i - 3).coerceAtLeast(0)
            sb.insert(0, s.substring(from, i))
            if (from > 0) sb.insert(0, ",")
            i = from
        }
        return (if (neg) "-" else "") + sb.toString()
    }

    /** 时刻写成 `14:32`（同一天只看时分；给不出时回空串，界面就不显示）。 */
    fun clock(atMs: Long): String {
        if (atMs <= 0L) return ""
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = atMs
        return pad2(cal.get(java.util.Calendar.HOUR_OF_DAY)) + ":" + pad2(cal.get(java.util.Calendar.MINUTE))
    }

    private fun pad2(n: Int): String = if (n < 10) "0" + n else n.toString()
}
